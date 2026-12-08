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
package org.eclipse.fennec.m2x.qvto.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EPackageRegistryImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.eclipse.fennec.m2x.qvto.api.BasicQvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoConfiguration;
import org.eclipse.fennec.m2x.qvto.api.QvtoEngine;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionContext;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.api.QvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;
import org.eclipse.fennec.m2x.qvto.engine.QvtoEngines;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * §8.2.1.6: a {@code modeltype} declares a name for its metamodel, and §8.4.8.1 resolves a
 * qualified type name against what the unit declared. The alias is therefore a qualifier of its
 * metamodel's types — {@code E::EClass} names what {@code ecore::EClass} names — and it is the
 * only qualifier that tells two metamodels apart when their root packages share a name. Only the
 * package name resolved, and the alias was reported as {@code Unknown type (E::EClass)} (#442).
 */
class QvtoModelTypeQualifierTest {

	private static final String ECORE = EcorePackage.eNS_URI;
	private static final String V1 = "http://example.org/m2x/qualifier/v1";
	private static final String V2 = "http://example.org/m2x/qualifier/v2";
	private static final String OUTER = "http://example.org/m2x/qualifier/outer";
	private static final String SHADOW = "http://example.org/m2x/qualifier/shadow";

	private EPackage.Registry registry;

	@BeforeEach
	void setUp() {
		registry = new EPackageRegistryImpl();
		registry.put(ECORE, EcorePackage.eINSTANCE);
		registry.put(V1, versioned("m", V1, "early"));
		registry.put(V2, versioned("m", V2, "later"));
		registry.put(OUTER, nested());
		registry.put(SHADOW, shadow());
	}

	@Test
	@DisplayName("the issue's reproduction: E::EClass names the class of the metamodel E uses")
	void theAliasQualifiesTheMetamodelsTypes() throws Exception {
		QvtoModelExtent out = new BasicQvtoModelExtent();
		QvtoExecutionResult result = run("""
				modeltype E uses '%s';
				transformation T(in s : E, out t : E) {
				    main() { s.objectsOfType(E::EClass)->map copy(); }
				    mapping E::EClass::copy() : E::EClass { name := self.name; }
				}
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), out);

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertEquals(List.of("Gauge", "Bridge", "Weir"), namesIn(out));
	}

	@Test
	@DisplayName("the alias qualifies a type expression as well")
	void theAliasQualifiesAVariablesType() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype E uses '%s';
				transformation T(in s : E, out t : E) {
				    main() {
				        var c : E::EClass := s.objectsOfType(E::EClass)->first();
				        log('first=' + c.name);
				    }
				}
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "first=Gauge");
	}

	@Test
	@DisplayName("two metamodels whose root packages share a name are told apart by their aliases")
	void twoMetamodelsOfOneName_areToldApartByTheAlias() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype V1 uses '%s';
				modeltype V2 uses '%s';
				transformation T(in a : V1, out b : V2) {
				    main() {
				        a.objectsOfType(V1::Thing)->forEach(old) {
				            b.rootObjects() += object V2::Thing { later := old.early + '!'; };
				        };
				    }
				}
				""".formatted(V1, V2), new BasicQvtoModelExtent(thing(V1, "early", "x")),
				new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
	}

	@Test
	@DisplayName("the alias reaches a type of a nested package of its metamodel")
	void theAliasReachesANestedPackage() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype O uses '%s';
				transformation T(in s : O, out t : O) {
				    main() {
				        var d := object O::Deep@t { mark := 'x'; };
				        var n := object O::inner::Deep@t { mark := 'y'; };
				        log('made=' + d.mark + n.mark);
				    }
				}
				""".formatted(OUTER), new BasicQvtoModelExtent(), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "made=xy");
	}

	@Test
	@DisplayName("the package name is still a qualifier")
	void thePackageNameStillQualifies() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype E uses '%s';
				transformation T(in s : E, out t : E) {
				    main() { log('n=' + s.objectsOfType(ecore::EClass)->size().repr()); }
				}
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "n=3");
	}

	@Test
	@DisplayName("an alias and a declared package of one name that disagree are reported")
	void anAliasAndAPackageThatDisagree_areReported() {
		// 'E' is the alias of Ecore and the name of the package the second modeltype declares,
		// and each has an EClass of its own
		QvtoParseException rejected = assertThrows(QvtoParseException.class, () -> run("""
				modeltype E uses '%s';
				modeltype S uses '%s';
				transformation T(in s : E, out t : S) {
				    main() { log(E::EClass.oclIsUndefined().repr()); }
				}
				""".formatted(ECORE, SHADOW), new BasicQvtoModelExtent(), new BasicQvtoModelExtent()));

		assertTrue(rejected.getMessage().contains("'E' is a model type and a package"),
				rejected.getMessage());
	}

	@Test
	@DisplayName("a name no model type and no package has is still an unknown type")
	void anUnknownQualifiedName_isStillReported() {
		QvtoParseException rejected = assertThrows(QvtoParseException.class, () -> run("""
				modeltype E uses '%s';
				transformation T(in s : E, out t : E) {
				    main() { log(E::Nope.oclIsUndefined().repr()); }
				}
				""".formatted(ECORE), new BasicQvtoModelExtent(), new BasicQvtoModelExtent()));

		assertTrue(rejected.getMessage().contains("Unknown type (E::Nope)"), rejected.getMessage());
	}

	@Test
	@DisplayName("a model type of several metamodels qualifies the types of all of them")
	void aModelTypeOfSeveralMetamodels_qualifiesThemAll() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype BOTH uses '%s', '%s';
				modeltype E uses '%s';
				transformation T(in s : E, out t : BOTH) {
				    main() {
				        var a := object BOTH::Thing@t { early := 'a'; };
				        log('both=' + a.early + (a.oclIsKindOf(BOTH::Thing)).repr());
				    }
				}
				""".formatted(V1, V2, ECORE), new BasicQvtoModelExtent(), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "both=atrue");
	}

	@Test
	@DisplayName("the alias qualifies wherever a type name stands: new, a typedef, oclIsKindOf")
	void theAliasQualifiesEveryPositionAType() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype E uses '%s';
				transformation T(in s : E, out t : E) {
				    typedef Named = E::EClass;
				    main() {
				        var made : Named := new E::EClass();
				        made.name := 'made';
				        log('made=' + made.name + made.oclIsKindOf(E::EClass).repr()
				            + s.objectsOfType(E::EClass)->size().repr());
				    }
				}
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "made=madetrue3");
	}

	// ==== #502: where the modeltype stands ====

	@Test
	@DisplayName("a modeltype below a braced transformation is seen inside the braces (#502)")
	void aModeltypeBelowABracedTransformation_isSeenInTheBraces() throws Exception {
		// §8.4.7 puts a modeltype and a transformation in one list of unit elements, with no
		// ordering between them, and §8.4.8.1 resolves a type name against the model types
		// "declared in the module"
		QvtoExecutionResult result = run("""
				transformation T(in s : E, out t : E) {
				    main() { log('n=' + s.objectsOfType(E::EClass)->size().repr()); }
				}
				modeltype E uses '%s';
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "n=3");
	}

	@Test
	@DisplayName("a modeltype below the braces qualifies by its package name too")
	void aModeltypeBelowTheBraces_qualifiesByPackageName() throws Exception {
		QvtoExecutionResult result = run("""
				transformation T(in s : E, out t : E) {
				    main() { log('n=' + s.objectsOfType(ecore::EClass)->size().repr()); }
				}
				modeltype E uses '%s';
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "n=3");
	}

	@Test
	@DisplayName("an unqualified type name of a modeltype below the braces resolves")
	void anUnqualifiedTypeName_ofAModeltypeBelowTheBraces_resolves() throws Exception {
		QvtoExecutionResult result = run("""
				transformation T(in s : E, out t : E) {
				    main() { log('n=' + s.objectsOfType(EClass)->size().repr()); }
				}
				modeltype E uses '%s';
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "n=3");
	}

	@Test
	@DisplayName("a modeltype below the braces types the model parameters and a mapping's context")
	void aModeltypeBelowTheBraces_typesTheDeclarationItself() throws Exception {
		QvtoModelExtent out = new BasicQvtoModelExtent();
		QvtoExecutionResult result = run("""
				transformation T(in s : E, out t : E) {
				    main() { s.objectsOfType(E::EClass)->map copy(); }
				    mapping E::EClass::copy() : E::EClass { name := self.name; }
				}
				modeltype E uses '%s';
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), out);

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertEquals(List.of("Gauge", "Bridge", "Weir"), namesIn(out));
	}

	@Test
	@DisplayName("a modeltype below an inline library is seen in its braces")
	void aModeltypeBelowAnInlineLibrary_isSeenInItsBraces() throws Exception {
		QvtoExecutionResult result = run("""
				library L {
				    helper nameOf(c : E::EClass) : String { return c.name; }
				}
				transformation T(in s : E, out t : E) {
				    main() { log('first=' + nameOf(s.objectsOfType(E::EClass)->first())); }
				}
				modeltype E uses '%s';
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "first=Gauge");
	}

	@Test
	@DisplayName("a modeltype above the braces keeps resolving")
	void aModeltypeAboveTheBraces_keepsResolving() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype E uses '%s';
				transformation T(in s : E, out t : E) {
				    main() { log('n=' + s.objectsOfType(E::EClass)->size().repr()); }
				}
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "n=3");
	}

	@Test
	@DisplayName("a modeltype below the declaration form keeps resolving")
	void aModeltypeBelowTheDeclarationForm_keepsResolving() throws Exception {
		QvtoExecutionResult result = run("""
				transformation T(in s : E, out t : E);
				main() { log('n=' + s.objectsOfType(E::EClass)->size().repr()); }
				modeltype E uses '%s';
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "n=3");
	}

	@Test
	@DisplayName("an nsURI no registry holds is still reported, wherever the modeltype stands")
	void anUnresolvableNsUri_isStillReported() {
		QvtoParseException rejected = assertThrows(QvtoParseException.class, () -> run("""
				transformation T(in s : E, out t : E) {
				    main() { log('x'); }
				}
				modeltype E uses 'http://example.org/m2x/qualifier/nothing';
				""", new BasicQvtoModelExtent(), new BasicQvtoModelExtent()));

		assertTrue(rejected.getMessage().contains("Failed to resolve metamodel"),
				rejected.getMessage());
	}

	@Test
	@DisplayName("the user guide's example: modeltype, typedef and intermediate class all below")
	void everyDeclarationBelowItsUse_resolves() throws Exception {
		QvtoExecutionResult result = run("""
				transformation T(in s : E, out t : E) {
				    main() {
				        var name : PersonName := 'John';
				        var tmp := object Tmp { label := name; };
				        log(tmp.label + s.objectsOfType(E::EClass)->size().repr());
				    }
				}
				modeltype E uses '%s';
				typedef PersonName = String;
				intermediate class Tmp { label : String; }
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "John3");
	}

	// ==== A model type is a type (§8.2.1.6, §8.1.21) ====

	@Test
	@DisplayName("a variable may be declared with a model type")
	void aVariable_mayBeDeclaredWithAModelType() throws Exception {
		// §8.1.21 declares one: `var qvtSpec : QVT;`, and §8.2.1.6 has a model type be "a
		// subclass of Class so that it is possible to define operations and properties on it"
		QvtoExecutionResult result = run("""
				modeltype E uses '%s';
				transformation T(in s : E, out t : E) {
				    main() {
				        var m : E := s;
				        log('var=' + m.objectsOfType(E::EClass)->size().repr());
				    }
				}
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "var=3");
	}

	@Test
	@DisplayName("a helper may take a model type as a parameter")
	void aHelper_mayTakeAModelType() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype E uses '%s';
				transformation T(in s : E, out t : E) {
				    helper count(m : E) : Integer { return m.objectsOfType(E::EClass)->size(); }
				    main() { log('helper=' + count(s).repr()); }
				}
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "helper=3");
	}

	@Test
	@DisplayName("a model type declared below the braces is a type there too")
	void aModelTypeBelowTheBraces_isATypeThere() throws Exception {
		QvtoExecutionResult result = run("""
				transformation T(in s : E, out t : E) {
				    helper count(m : E) : Integer { return m.objectsOfType(E::EClass)->size(); }
				    main() { log('helper=' + count(s).repr()); }
				}
				modeltype E uses '%s';
				""".formatted(ECORE), new BasicQvtoModelExtent(river()), new BasicQvtoModelExtent());

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertLogged(result, "helper=3");
	}

	@Test
	@DisplayName("a model type named like a type of a declared metamodel is reported")
	void aModelTypeNamedLikeAType_isReported() {
		// §8.4.8.1: "If the resolution rule provides more than one result, the specification is
		// erroneous" — 'Thing' is the model type and a class of the metamodel it declares
		QvtoParseException rejected = assertThrows(QvtoParseException.class, () -> run("""
				modeltype Thing uses '%s';
				transformation T(in s : Thing, out t : Thing) {
				    main() { var x : Thing; log('x'); }
				}
				""".formatted(V1), new BasicQvtoModelExtent(), new BasicQvtoModelExtent()));

		assertTrue(rejected.getMessage().contains("'Thing' is a model type and a type of a"),
				rejected.getMessage());
	}

	// --- helpers ---

	private QvtoExecutionResult run(String source, QvtoModelExtent... extents) throws Exception {
		QvtoEngine engine = QvtoEngines.create(QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.packageRegistry(registry).build());
		return engine.execute(engine.parse(source, "T"), QvtoExecutionContext.of(extents));
	}

	/** The input of the issue: a package with three EClasses. */
	private static EPackage river() {
		EPackage pkg = EcoreFactory.eINSTANCE.createEPackage();
		pkg.setName("river");
		pkg.setNsURI("http://example.org/m2x/qualifier/river");
		pkg.setNsPrefix("river");
		for (String name : List.of("Gauge", "Bridge", "Weir")) {
			EClass eClass = EcoreFactory.eINSTANCE.createEClass();
			eClass.setName(name);
			pkg.getEClassifiers().add(eClass);
		}
		return pkg;
	}

	/** Two metamodels of one root package name, each with its own attribute on {@code Thing}. */
	private static EPackage versioned(String name, String nsURI, String attribute) {
		EPackage pkg = EcoreFactory.eINSTANCE.createEPackage();
		pkg.setName(name);
		pkg.setNsURI(nsURI);
		pkg.setNsPrefix(nsURI.substring(nsURI.lastIndexOf('/') + 1));
		pkg.getEClassifiers().add(classWith("Thing", attribute));
		return pkg;
	}

	private static EPackage nested() {
		EPackage outer = EcoreFactory.eINSTANCE.createEPackage();
		outer.setName("outer");
		outer.setNsURI(OUTER);
		outer.setNsPrefix("outer");
		EPackage inner = EcoreFactory.eINSTANCE.createEPackage();
		inner.setName("inner");
		inner.setNsURI(OUTER + "/inner");
		inner.setNsPrefix("inner");
		inner.getEClassifiers().add(classWith("Deep", "mark"));
		outer.getESubpackages().add(inner);
		return outer;
	}

	/** A package that is named like the alias of another model type, with a class of its own. */
	private static EPackage shadow() {
		EPackage pkg = EcoreFactory.eINSTANCE.createEPackage();
		pkg.setName("E");
		pkg.setNsURI(SHADOW);
		pkg.setNsPrefix("E");
		pkg.getEClassifiers().add(classWith("EClass", "mark"));
		return pkg;
	}

	private static EClass classWith(String className, String attributeName) {
		EClass eClass = EcoreFactory.eINSTANCE.createEClass();
		eClass.setName(className);
		EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
		attribute.setName(attributeName);
		attribute.setEType(EcorePackage.Literals.ESTRING);
		eClass.getEStructuralFeatures().add(attribute);
		return eClass;
	}

	private EObject thing(String nsURI, String attribute, String value) {
		EClass thing = (EClass) registry.getEPackage(nsURI).getEClassifier("Thing");
		EObject object = EcoreUtil.create(thing);
		object.eSet(thing.getEStructuralFeature(attribute), value);
		return object;
	}

	private static List<String> namesIn(QvtoModelExtent extent) {
		return extent.getContents().stream()
				.filter(EClass.class::isInstance).map(EClass.class::cast)
				.map(EClass::getName).toList();
	}

	private static void assertLogged(QvtoExecutionResult result, String expected) {
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains(expected)),
				() -> "Expected log containing '" + expected + "' but diagnostics were: " + result.diagnostics());
	}
}
