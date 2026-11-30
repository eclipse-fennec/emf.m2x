/*
 * ******************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Data In Motion Consulting - initial implementation
 * ******************************************************************
 */
package org.eclipse.fennec.m2x.qvtd.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fennec.m2x.model.ocl.PropertyCallExp;
import org.eclipse.fennec.m2x.model.ocl.Variable;
import org.eclipse.fennec.m2x.model.qvtbase.Function;
import org.eclipse.fennec.m2x.model.qvtrelation.RelationalTransformation;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.parser.AbstractExpressionBuilder;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.eclipse.fennec.m2x.qvtd.api.QvtdConfiguration;
import org.eclipse.fennec.m2x.qvtd.api.QvtdEngine;
import org.eclipse.fennec.m2x.qvtd.api.QvtdExecutionContext;
import org.eclipse.fennec.m2x.qvtd.api.QvtdExecutionResult;
import org.eclipse.fennec.m2x.qvtd.api.QvtdModelExtent;
import org.eclipse.fennec.m2x.qvtd.api.QvtdParseException;
import org.eclipse.fennec.m2x.qvtd.engine.QvtdEngines;
import org.eclipse.fennec.m2x.qvtd.parser.QvtrParserSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * OCL v2.4 §9.4.1: a property name with a leading underscore "is first looked up in the metamodel
 * with the underscore prefix, and if no value is found, the symbol is looked up again without the
 * underscore prefix" — the escape OCL 2.0 and 2.2 used, deprecated by §9.3 and kept for
 * compatibility (#439).
 *
 * <p>Second, not first: the name as written wins, and only a miss falls back. Nothing outside a
 * metamodel lookup is touched, so a relation variable, a domain variable or a query parameter
 * keeps the name it was declared with. QVT-R had the prefix as a rewrite of the spelling, for the
 * 15 reserved words of §7.13.2 alone; that is what this replaces.
 */
class QvtrDeprecatedEscapeTest {

	private static final String NS_URI = "http://example.org/m2x/qvtr/deprecated-escape";

	/** A keyword literal of an ANTLR grammar: {@code 'post'}. */
	private static final Pattern KEYWORD = Pattern.compile("'([A-Za-z][A-Za-z0-9_]*)'");

	@Test
	@DisplayName("_post reaches the feature post when the metamodel has no _post")
	void aMissingUnderscoreName_fallsBackToTheNameWithoutIt() throws Exception {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		EClass item = (EClass) kw.getEClassifier("Item");

		RelationalTransformation t = engine(kw).parse(probe("_post"), "test");

		assertSame(item.getEStructuralFeature("post"), referredProperty(t));
	}

	@Test
	@DisplayName("a feature really called _post wins: the lookup as written comes first (§9.4.1)")
	void anExistingUnderscoreName_isNotShadowed() throws Exception {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		EClass item = (EClass) kw.getEClassifier("Item");
		EAttribute underscored = EcoreFactory.eINSTANCE.createEAttribute();
		underscored.setName("_post");
		underscored.setEType(EcorePackage.Literals.ESTRING);
		item.getEStructuralFeatures().add(underscored);
		QvtdEngine engine = engine(kw);

		assertSame(underscored, referredProperty(engine.parse(probe("_post"), "test")),
				"_post has to reach the feature of that name, not post");
		assertSame(item.getEStructuralFeature("post"),
				referredProperty(engine.parse(probe("_'post'"), "test")));
	}

	@Test
	@DisplayName("an underscore name with nothing to fall back to stays unresolved, not invented")
	void anUnderscorePrefixedName_isNotInvented() throws Exception {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));

		EStructuralFeature property = referredProperty(engine(kw).parse(probe("_label"), "test"));

		assertEquals("_label", property.getName(),
				"neither _label nor label is a feature, so the name stays as written");
		assertTrue(AbstractExpressionBuilder.isUnresolvedProperty(property),
				"nothing was invented for it: " + property);
	}

	@Test
	@DisplayName("_<keyword> reaches the feature <keyword>, for every keyword of the grammar")
	void everyKeyword_isReachableThroughTheDeprecatedEscape() {
		// Not the set the code keys on — it keys on nothing. These are the names an author would
		// have escaped in OCL 2.0, so they are what the compatibility behaviour is for. The 15
		// reserved words of §7.13.2 are 15 of them; the escape used to reach only those.
		Set<String> keywords = grammarKeywords();
		assertTrue(keywords.contains("post"), "'post' has to be among the grammar's keywords");
		assertTrue(keywords.contains("key"), "'key' has to be among the grammar's keywords");

		EPackage kw = packageWithFeaturesNamed(keywords);
		EClass item = (EClass) kw.getEClassifier("Item");
		QvtdEngine engine = engine(kw);

		List<String> unresolved = new ArrayList<>();
		for (String word : keywords) {
			try {
				RelationalTransformation t = engine.parse(probe("_" + word), "test");
				if (referredProperty(t) != item.getEStructuralFeature(word)) {
					unresolved.add(word);
				}
			} catch (QvtdParseException notParsed) {
				unresolved.add(word + " (" + notParsed.getMessage() + ")");
			}
		}
		assertEquals(List.of(), unresolved, "keywords the deprecated escape does not reach");
	}

	@Test
	@DisplayName("a key part written with the deprecated prefix reaches the feature")
	void aKeyPart_takesTheDeprecatedEscape() throws Exception {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		EClass item = (EClass) kw.getEClassifier("Item");

		RelationalTransformation t = engine(kw).parse("""
				transformation T(src : kwmm, tgt : kwmm) {
				key Item { _post };
				top relation R {
				v : String;
				checkonly domain src a : Item { name = v };
				enforce domain tgt b : Item { name = v };
				}
				}
				""", "test");

		assertEquals(List.of(item.getEStructuralFeature("post")), t.getOwnedKey().get(0).getPart());
		assertEquals(List.of("test:2:11: '_post' is a deprecated escape of 'post'; write _'post' (§9.3)"),
				List.copyOf(t.getEAnnotation(QvtrParserSupport.WARNINGS_ANNOTATION)
						.getDetails().values()));
	}

	@Test
	@DisplayName("a relation variable declared with a leading underscore keeps its name")
	void anUnderscoreRelationVariable_isNotRewritten() throws Exception {
		// _post used to be rewritten to post before anything was looked up — but only because
		// 'post' happened to be on a list of 15 words. Neither the rewrite nor the list is left.
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));

		RelationalTransformation t = engine(kw).parse("""
				transformation T(src : kwmm, tgt : kwmm) {
				top relation R {
				_post : String;
				checkonly domain src a : Item { name = _post };
				enforce domain tgt b : Item { name = _post };
				}
				}
				""", "test");

		assertTrue(variableNames(t).contains("_post"), "" + variableNames(t));
	}

	@Test
	@DisplayName("a domain variable declared with a leading underscore keeps its name")
	void anUnderscoreDomainVariable_isNotRewritten() throws Exception {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));

		RelationalTransformation t = engine(kw).parse("""
				transformation T(src : kwmm, tgt : kwmm) {
				top relation R {
				v : String;
				checkonly domain src _post : Item { name = v };
				enforce domain tgt b : Item { name = v };
				}
				}
				""", "test");

		assertTrue(variableNames(t).contains("_post"), "" + variableNames(t));
	}

	@Test
	@DisplayName("a query parameter declared with a leading underscore keeps its name")
	void anUnderscoreQueryParameter_isNotRewritten() throws Exception {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));

		RelationalTransformation t = engine(kw).parse("""
				transformation T(src : kwmm, tgt : kwmm) {
				query q(_post : String) : String { _post }
				top relation R {
				v : String;
				checkonly domain src a : Item { name = v };
				enforce domain tgt b : Item { name = v };
				}
				}
				""", "test");

		assertEquals("_post", query(t).getEParameters().get(0).getName(),
				"a parameter name is not a metamodel lookup, so nothing is deprecated here");
	}

	@Test
	@DisplayName("the fallback is reported as deprecated: a WARNING at the name when the transformation runs")
	void theDeprecatedEscape_isWarnedAbout() throws Exception {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		QvtdEngine engine = engine(kw);
		RelationalTransformation t = engine.parse(probe("_post"), "test");

		QvtdExecutionResult result = engine.execute(t, QvtdExecutionContext.enforce("tgt",
				Map.of("src", QvtdModelExtent.of(), "tgt", QvtdModelExtent.of())));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getSeverity() == Diagnostic.WARNING
				&& d.getMessage().equals(
						"test:6:10: '_post' is a deprecated escape of 'post'; write _'post' (§9.3)")),
				"" + result.diagnostics());
	}

	@Test
	@DisplayName("a property the metamodel declares is not warned about")
	void aResolvedName_isNotWarnedAbout() throws Exception {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		QvtdEngine engine = engine(kw);
		RelationalTransformation t = engine.parse(probe("post"), "test");

		QvtdExecutionResult result = engine.execute(t, QvtdExecutionContext.enforce("tgt",
				Map.of("src", QvtdModelExtent.of(), "tgt", QvtdModelExtent.of())));

		assertEquals(List.of(), result.diagnostics().stream().map(Diagnostic::getMessage).toList(),
				"the first lookup found it, so there is nothing deprecated to report");
	}

	// ==================== Helpers ====================

	/** Every keyword literal of the QVT-R grammar and the OCL grammar it imports. */
	private static Set<String> grammarKeywords() {
		Set<String> keywords = new TreeSet<>();
		for (String grammar : List.of("/grammar/QvtR.g4", "/grammar/Ocl.g4")) {
			Matcher matcher = KEYWORD.matcher(withoutComments(resource(grammar)));
			while (matcher.find()) {
				keywords.add(matcher.group(1));
			}
		}
		return keywords;
	}

	private static String resource(String path) {
		try (InputStream in = QvtrDeprecatedEscapeTest.class.getResourceAsStream(path)) {
			assertNotNull(in, path + " has to be on the classpath");
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			return fail("cannot read " + path, e);
		}
	}

	private static String withoutComments(String grammar) {
		return grammar.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\n]*", "");
	}

	private static EPackage packageWithFeaturesNamed(Set<String> names) {
		EPackage kw = EcoreFactory.eINSTANCE.createEPackage();
		kw.setName("kwmm");
		kw.setNsPrefix("kwmm");
		kw.setNsURI(NS_URI);
		EClass item = EcoreFactory.eINSTANCE.createEClass();
		item.setName("Item");
		for (String name : new TreeSet<>(names).descendingSet()) {
			EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
			attribute.setName(name);
			attribute.setEType(EcorePackage.Literals.ESTRING);
			item.getEStructuralFeatures().add(attribute);
		}
		EAttribute name = EcoreFactory.eINSTANCE.createEAttribute();
		name.setName("name");
		name.setEType(EcorePackage.Literals.ESTRING);
		item.getEStructuralFeatures().add(name);
		kw.getEClassifiers().add(item);
		return kw;
	}

	/** A transformation whose only navigation is {@code a.<access>}, on line 6 at column 10. */
	private static String probe(String access) {
		return """
				transformation T(src : kwmm, tgt : kwmm) {
				top relation R {
				v : String;
				checkonly domain src a : Item { name = v };
				enforce domain tgt b : Item { name = v };
				where { a.%s = v; }
				}
				}
				""".formatted(access);
	}

	private static QvtdEngine engine(EPackage kw) {
		return QvtdEngines.create(QvtdConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.registerPackage(kw).build());
	}

	private static EStructuralFeature referredProperty(RelationalTransformation t) {
		for (Iterator<EObject> it = EcoreUtil.getAllContents(t, true); it.hasNext();) {
			if (it.next() instanceof PropertyCallExp call) {
				return call.getReferredProperty();
			}
		}
		return fail("no property call in the parsed transformation");
	}

	private static Function query(RelationalTransformation t) {
		for (Iterator<EObject> it = EcoreUtil.getAllContents(t, true); it.hasNext();) {
			if (it.next() instanceof Function function) {
				return function;
			}
		}
		return fail("no query in the parsed transformation");
	}

	/** The names of the variables the first relation holds, sorted. */
	private static List<String> variableNames(RelationalTransformation t) {
		return t.getRule().get(0).eContents().stream()
				.filter(Variable.class::isInstance).map(v -> ((Variable) v).getName()).sorted()
				.toList();
	}
}
