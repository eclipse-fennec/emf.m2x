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
package org.eclipse.fennec.m2x.ocl.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EPackageRegistryImpl;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.fennec.m2x.model.ocl.PropertyCallExp;
import org.eclipse.fennec.m2x.ocl.api.OclContext;
import org.eclipse.fennec.m2x.ocl.api.OclEngine;
import org.eclipse.fennec.m2x.ocl.api.OclParseException;
import org.eclipse.fennec.m2x.ocl.api.OclParsedExpression;
import org.eclipse.fennec.m2x.ocl.engine.OclEngines;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * OCL v2.4 §9.4.1: a property name with a leading underscore "is first looked up in the metamodel
 * with the underscore prefix, and if no value is found, the symbol is looked up again without the
 * underscore prefix" — the escape OCL 2.0 and 2.2 used, deprecated by §9.3 and kept for
 * compatibility. QVT-O and MTL do this since #430, OCL itself since #440.
 *
 * <p>Second, not first: the name as written wins, and only a miss falls back. Nothing outside a
 * metamodel lookup is touched, so a {@code let} variable keeps the name it was declared with.
 */
class OclDeprecatedEscapeTest {

	private static final String NS_URI = "http://example.org/m2x/ocl/deprecated-escape";

	/** A keyword literal of an ANTLR grammar: {@code 'post'}. */
	private static final Pattern KEYWORD = Pattern.compile("'([A-Za-z][A-Za-z0-9_]*)'");

	@Test
	@DisplayName("#440: _post reaches the feature post when the metamodel has no _post")
	void aMissingUnderscoreName_fallsBackToTheNameWithoutIt() throws OclParseException {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		EClass item = (EClass) kw.getEClassifier("Item");

		assertSame(item.getEStructuralFeature("post"),
				referredProperty(engine(kw).parse("self._post", item)));
	}

	@Test
	@DisplayName("#440: a feature really called _post wins: the lookup as written comes first")
	void anExistingUnderscoreName_isNotShadowed() throws OclParseException {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		EClass item = (EClass) kw.getEClassifier("Item");
		EAttribute underscored = EcoreFactory.eINSTANCE.createEAttribute();
		underscored.setName("_post");
		underscored.setEType(EcorePackage.Literals.ESTRING);
		item.getEStructuralFeatures().add(underscored);
		OclEngine engine = engine(kw);

		assertSame(underscored, referredProperty(engine.parse("self._post", item)),
				"_post has to reach the feature of that name, not post");
		assertSame(item.getEStructuralFeature("post"), referredProperty(engine.parse("self._'post'", item)));
	}

	@Test
	@DisplayName("#440: an underscore name with nothing to fall back to is reported as written")
	void anUnderscorePrefixedName_isNotInvented() {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		EClass item = (EClass) kw.getEClassifier("Item");
		OclEngine strict = OclEngines.create(new OclParserSupport(registry(kw)).strictPropertyResolution(true));

		OclParseException rejected = assertThrows(OclParseException.class,
				() -> strict.parse("self._label", item));

		assertTrue(rejected.getMessage().contains("Unknown property (Item::_label)"),
				"neither _label nor label is a feature, so the name is reported as written: "
						+ rejected.getMessage());
	}

	@Test
	@DisplayName("#440: _<keyword> reaches the feature <keyword>, for every keyword of the grammar")
	void everyKeyword_isReachableThroughTheDeprecatedEscape() {
		Set<String> keywords = grammarKeywords();
		assertTrue(keywords.contains("post"), "'post' has to be among the grammar's keywords");

		EPackage kw = packageWithFeaturesNamed(keywords);
		EClass item = (EClass) kw.getEClassifier("Item");
		OclEngine engine = engine(kw);

		List<String> unresolved = new ArrayList<>();
		for (String word : keywords) {
			try {
				if (referredProperty(engine.parse("self._" + word, item)) != item.getEStructuralFeature(word)) {
					unresolved.add(word);
				}
			} catch (OclParseException notParsed) {
				unresolved.add(word + " (" + notParsed.getMessage() + ")");
			}
		}
		assertEquals(List.of(), unresolved, "keywords the deprecated escape does not reach");
	}

	@Test
	@DisplayName("#440: the fallback is reported as deprecated, at the name")
	void theDeprecatedEscape_isWarnedAbout() throws OclParseException {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		EClass item = (EClass) kw.getEClassifier("Item");

		OclParsedExpression parsed = engine(kw).parseWithDiagnostics("self._post", item);

		assertSame(item.getEStructuralFeature("post"), referredProperty(parsed.expression()));
		assertEquals(List.of("1:5: '_post' is a deprecated escape of 'post'; write _'post' (§9.3)"),
				parsed.warnings().stream().map(OclDeprecatedEscapeTest::at).toList());
	}

	@Test
	@DisplayName("#440: the name as written needs no warning")
	void theNameAsWritten_isNotWarnedAbout() throws OclParseException {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		EClass item = (EClass) kw.getEClassifier("Item");

		assertEquals(List.of(), engine(kw).parseWithDiagnostics("self._'post'", item).warnings());
	}

	@Test
	@DisplayName("#440: a let variable with a leading underscore keeps its name")
	void anUnderscoreVariable_isNotRewritten() throws OclParseException {
		EPackage kw = packageWithFeaturesNamed(Set.of("post"));
		EClass item = (EClass) kw.getEClassifier("Item");

		assertEquals("local", engine(kw).evaluate("let _post : String = 'local' in _post",
				OclContext.of(kw.getEFactoryInstance().create(item))));
	}

	// ==================== Helpers ====================

	private static String at(Resource.Diagnostic warning) {
		return warning.getLine() + ":" + warning.getColumn() + ": " + warning.getMessage();
	}

	private static EStructuralFeature referredProperty(Object parsed) {
		return parsed instanceof PropertyCallExp call ? call.getReferredProperty()
				: fail("not a property call: " + parsed);
	}

	private static EPackage packageWithFeaturesNamed(Set<String> names) {
		EPackage kw = EcoreFactory.eINSTANCE.createEPackage();
		kw.setName("kw");
		kw.setNsPrefix("kw");
		kw.setNsURI(NS_URI);
		EClass item = EcoreFactory.eINSTANCE.createEClass();
		item.setName("Item");
		for (String name : names) {
			EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
			attribute.setName(name);
			attribute.setEType(EcorePackage.Literals.ESTRING);
			item.getEStructuralFeatures().add(attribute);
		}
		kw.getEClassifiers().add(item);
		return kw;
	}

	private static EPackage.Registry registry(EPackage kw) {
		EPackage.Registry registry = new EPackageRegistryImpl();
		registry.put(kw.getNsURI(), kw);
		registry.put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
		return registry;
	}

	private static OclEngine engine(EPackage kw) {
		return OclEngines.create(new OclParserSupport(registry(kw)));
	}

	/** Every keyword literal the OCL grammar declares. */
	private static Set<String> grammarKeywords() {
		Set<String> keywords = new TreeSet<>();
		Matcher matcher = KEYWORD.matcher(withoutComments(resource("/grammar/Ocl.g4")));
		while (matcher.find()) {
			keywords.add(matcher.group(1));
		}
		return keywords;
	}

	private static String resource(String path) {
		try (InputStream in = OclDeprecatedEscapeTest.class.getResourceAsStream(path)) {
			assertNotNull(in, path + " has to be on the classpath");
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			return fail("cannot read " + path, e);
		}
	}

	private static String withoutComments(String grammar) {
		return grammar.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\n]*", "");
	}
}
