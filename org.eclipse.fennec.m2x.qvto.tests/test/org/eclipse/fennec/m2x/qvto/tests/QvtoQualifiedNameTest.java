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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EPackageRegistryImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.api.OclContext;
import org.eclipse.fennec.m2x.ocl.api.OclEngine;
import org.eclipse.fennec.m2x.ocl.engine.OclEngines;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.eclipse.fennec.m2x.qvto.api.BasicQvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoConfiguration;
import org.eclipse.fennec.m2x.qvto.api.QvtoEngine;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionContext;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;
import org.eclipse.fennec.m2x.qvto.engine.QvtoEngines;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Path names of QVT-O (§8.4.7, OCL v2.4 §7.5.7): an enumeration literal qualified with its
 * package, and a classifier of a nested package. Both resolve in the OCL engine; QVT-O read the
 * whole path as a type name and reported an unknown type (#451).
 */
class QvtoQualifiedNameTest {

	private static final String NOTES = "http://example.org/m2x/qvto/notes";
	private static final String P = "http://example.org/m2x/qvto/p";
	private static final String Q = "http://example.org/m2x/qvto/q";
	private static final String ROOT = "http://example.org/m2x/qvto/root";

	/** The literal counted by the transformation of the issue, written two ways. */
	@Nested
	class EnumerationLiterals {

		@Test
		@DisplayName("notes::Shade::RED counts the red notes, as Shade::RED does")
		void aPackageQualifiedLiteral_namesTheLiteral() throws Exception {
			assertEquals("kept 2", countedWith("notes::Shade::RED"));
			assertEquals("kept 2", countedWith("Shade::RED"));
		}

		@Test
		@DisplayName("the OCL engine resolves the same literal — QVT-O may not refuse what OCL admits")
		void theOclEngineResolvesTheSameLiteral() throws Exception {
			EPackage notes = notes();
			EPackage.Registry registry = new EPackageRegistryImpl();
			registry.put(NOTES, notes);
			OclEngine ocl = OclEngines.create(new OclParserSupport(registry));
			EClass note = (EClass) notes.getEClassifier("Note");

			EObject red = note(notes, "RED");
			assertEquals(Boolean.TRUE, ocl.evaluate(
					ocl.parse("self.shade = notes::Shade::RED", note), OclContext.of(red)));
		}

		@Test
		@DisplayName("a literal the enumeration does not have is reported as such, not as an unknown type")
		void anUnknownLiteralOfAKnownEnumeration_isReportedAsSuch() {
			QvtoParseException ex = assertThrows(QvtoParseException.class,
					() -> parseCount("notes::Shade::GREEN"));

			assertTrue(errorText(ex).contains("Unknown enumeration literal (notes::Shade::GREEN)"),
					errorText(ex));
		}

		@Test
		@DisplayName("the qualifier reaches the target metamodel's literal where both have a Kind")
		void aLiteralOfTheTargetMetamodel_isWritten() throws Exception {
			assertEquals("B", kindAfter("result.kind := q::Kind::B;"));
		}

		@Test
		@DisplayName("§8.4.8.1: unqualified, a literal of two metamodels is erroneous, not the first one")
		void anUnqualifiedLiteralOfTwoMetamodels_isAmbiguous() {
			QvtoParseException ex = assertThrows(QvtoParseException.class,
					() -> kindAfter("result.kind := Kind::B;"));

			String text = errorText(ex);
			assertTrue(text.contains("Enumeration 'Kind' is ambiguous"), text);
			assertTrue(text.contains("p::Kind") && text.contains("q::Kind"), text);
		}

		@Test
		@DisplayName("one metamodel declared twice is not two — the short form stays unambiguous")
		void aMetamodelDeclaredTwice_leavesTheShortFormAlone() throws Exception {
			EPackage notes = notes();
			assertNotNull(engine(notes).parse("""
					modeltype IN uses '%s';
					modeltype OUT uses '%s';
					transformation T(in s : IN, out t : OUT);
					main() {}
					query Note::probe() : Boolean { self.shade = Shade::RED }
					""".formatted(NOTES, NOTES), "T"));
		}

		@Test
		@DisplayName("a mismatch between two enumerations of one name is named by package")
		void aMismatchBetweenEnumerationsOfOneName_isNamedByPackage() {
			QvtoParseException ex = assertThrows(QvtoParseException.class,
					() -> kindAfter("result.kind := self.kind;"));

			assertTrue(errorText(ex).contains("A p::Kind cannot be assigned to a q::Kind"),
					errorText(ex));
		}
	}

	/** §7.5.7: Packagename1::Packagename2::Typename. */
	@Nested
	class NestedPackagePaths {

		@Test
		@DisplayName("a classifier of a nested package is reached by its full path")
		void aTypeOfANestedPackage_resolves() throws Exception {
			assertNotNull(parseInRoot("root::sub::Item"));
			assertNotNull(parseInRoot("root::Box"));
		}

		@Test
		@DisplayName("a literal of a nested package's enumeration is reached by either path")
		void aLiteralOfANestedPackage_resolves() throws Exception {
			assertNotNull(parseInRoot("root::sub::Tone::HIGH"));
			assertNotNull(parseInRoot("sub::Tone::HIGH"));
		}

		@Test
		@DisplayName("a path that names no classifier is still an unknown type")
		void anUnknownPath_isReported() {
			QvtoParseException ex = assertThrows(QvtoParseException.class,
					() -> parseInRoot("root::nope::Item"));

			assertTrue(errorText(ex).contains("Unknown type (root::nope::Item)"), errorText(ex));
		}
	}

	// ==================== The transformation of the issue ====================

	/** The issue's script, with the literal written as given; returns the kept class's name. */
	private static String countedWith(String literal) throws Exception {
		EPackage notes = notes();
		QvtoEngine engine = engine(notes);
		OperationalTransformation t = engine.parse(countSource(literal), "T");

		BasicQvtoModelExtent src = new BasicQvtoModelExtent();
		for (String shade : List.of("RED", "BLUE", "RED")) {
			src.getContents().add(note(notes, shade));
		}
		BasicQvtoModelExtent dst = new BasicQvtoModelExtent();

		QvtoExecutionResult result = engine.execute(t,
				QvtoExecutionContext.of(List.of(src, dst), Map.of()));

		assertEquals(List.of(), result.diagnostics().stream().map(Object::toString).toList());
		assertEquals(1, dst.getContents().size());
		return ((EClass) dst.getContents().get(0)).getName();
	}

	private static void parseCount(String literal) throws QvtoParseException {
		engine(notes()).parse(countSource(literal), "T");
	}

	private static String countSource(String literal) {
		return """
				modeltype E uses 'http://www.eclipse.org/emf/2002/Ecore';
				modeltype N uses '%s';
				transformation T(in s : N, out t : E);
				main() {
					object ecore::EClass {
						name := 'kept ' + s.objectsOfType(notes::Note)->select(n | n.shade = %s)->size().toString();
					};
				}
				""".formatted(NOTES, literal);
	}

	// ==================== Two metamodels, one enumeration name ====================

	/** The statement in a mapping from p::Holder to q::Holder; returns the target's kind. */
	private static String kindAfter(String statement) throws Exception {
		EPackage p = holders("p", P);
		EPackage q = holders("q", Q);
		QvtoEngine engine = engine(p, q);
		OperationalTransformation t = engine.parse("""
				modeltype PP uses '%s';
				modeltype QQ uses '%s';
				transformation T(in s : PP, out o : QQ);
				main() { s.objectsOfType(p::Holder)->map toHolder(); }
				mapping p::Holder::toHolder() : q::Holder { %s }
				""".formatted(P, Q, statement), "T");

		EClass source = (EClass) p.getEClassifier("Holder");
		EObject in = EcoreUtil.create(source);
		in.eSet(source.getEStructuralFeature("kind"),
				((EEnum) p.getEClassifier("Kind")).getEEnumLiteral("B").getInstance());
		BasicQvtoModelExtent src = new BasicQvtoModelExtent(in);
		BasicQvtoModelExtent dst = new BasicQvtoModelExtent();

		QvtoExecutionResult result = engine.execute(t,
				QvtoExecutionContext.of(List.of(src, dst), Map.of()));

		assertEquals(List.of(), result.diagnostics().stream().map(Object::toString).toList());
		EClass target = (EClass) q.getEClassifier("Holder");
		return String.valueOf(dst.getContents().get(0).eGet(target.getEStructuralFeature("kind")));
	}

	// ==================== Nested packages ====================

	private static OperationalTransformation parseInRoot(String path) throws QvtoParseException {
		return engine(root()).parse("""
				modeltype R uses '%s';
				transformation T(in s : R);
				main() {}
				query Box::probe() : String { (%s).toString() }
				""".formatted(ROOT, path), "T");
	}

	// ==================== Metamodels ====================

	/** {@code enum Shade { RED, BLUE }} and {@code class Note { shade : Shade }}. */
	private static EPackage notes() {
		EPackage notes = ePackage("notes", NOTES);
		EEnum shade = eEnum(notes, "Shade", "RED", "BLUE");
		EClass note = EcoreFactory.eINSTANCE.createEClass();
		note.setName("Note");
		note.getEStructuralFeatures().add(eAttribute("shade", shade));
		notes.getEClassifiers().add(note);
		return notes;
	}

	private static EObject note(EPackage notes, String shade) {
		EClass note = (EClass) notes.getEClassifier("Note");
		EObject instance = EcoreUtil.create(note);
		instance.eSet(note.getEStructuralFeature("shade"),
				((EEnum) notes.getEClassifier("Shade")).getEEnumLiteral(shade).getInstance());
		return instance;
	}

	/** {@code enum Kind { A, B }} and {@code class Holder { kind : Kind; label : EString }}. */
	private static EPackage holders(String name, String nsURI) {
		EPackage pkg = ePackage(name, nsURI);
		EEnum kind = eEnum(pkg, "Kind", "A", "B");
		EClass holder = EcoreFactory.eINSTANCE.createEClass();
		holder.setName("Holder");
		holder.getEStructuralFeatures().add(eAttribute("kind", kind));
		holder.getEStructuralFeatures().add(eAttribute("label", EcorePackage.Literals.ESTRING));
		pkg.getEClassifiers().add(holder);
		return pkg;
	}

	/** {@code root} with {@code Box}, and a nested {@code sub} with {@code Item} and {@code Tone}. */
	private static EPackage root() {
		EPackage root = ePackage("root", ROOT);
		EClass box = EcoreFactory.eINSTANCE.createEClass();
		box.setName("Box");
		root.getEClassifiers().add(box);
		EPackage sub = ePackage("sub", ROOT + "/sub");
		root.getESubpackages().add(sub);
		EClass item = EcoreFactory.eINSTANCE.createEClass();
		item.setName("Item");
		sub.getEClassifiers().add(item);
		eEnum(sub, "Tone", "HIGH", "LOW");
		return root;
	}

	private static EPackage ePackage(String name, String nsURI) {
		EPackage pkg = EcoreFactory.eINSTANCE.createEPackage();
		pkg.setName(name);
		pkg.setNsPrefix(name);
		pkg.setNsURI(nsURI);
		return pkg;
	}

	private static EEnum eEnum(EPackage owner, String name, String... literals) {
		EEnum eEnum = EcoreFactory.eINSTANCE.createEEnum();
		eEnum.setName(name);
		for (int value = 0; value < literals.length; value++) {
			EEnumLiteral literal = EcoreFactory.eINSTANCE.createEEnumLiteral();
			literal.setName(literals[value]);
			literal.setValue(value);
			eEnum.getELiterals().add(literal);
		}
		owner.getEClassifiers().add(eEnum);
		return eEnum;
	}

	private static EAttribute eAttribute(String name, org.eclipse.emf.ecore.EClassifier type) {
		EAttribute attribute = EcoreFactory.eINSTANCE.createEAttribute();
		attribute.setName(name);
		attribute.setEType(type);
		return attribute;
	}

	// ==================== Engine ====================

	private static QvtoEngine engine(EPackage... packages) {
		QvtoConfiguration.Builder builder = QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.registerPackage(EcorePackage.eINSTANCE);
		for (EPackage pkg : packages) {
			builder = builder.registerPackage(pkg);
		}
		return QvtoEngines.create(builder.build());
	}

	private static String errorText(QvtoParseException ex) {
		return ex.getErrors().stream().map(Object::toString).reduce("", (a, b) -> a + "\n" + b);
	}
}
