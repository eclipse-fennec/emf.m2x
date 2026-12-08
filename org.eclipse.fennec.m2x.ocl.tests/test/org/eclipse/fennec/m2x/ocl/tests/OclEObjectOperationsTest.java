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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collection;
import java.util.Map;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EPackageRegistryImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fennec.m2x.ocl.api.OclContext;
import org.eclipse.fennec.m2x.ocl.api.OclEngine;
import org.eclipse.fennec.m2x.ocl.api.OclParseException;
import org.eclipse.fennec.m2x.ocl.api.OclResult;
import org.eclipse.fennec.m2x.ocl.engine.OclEngines;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The reflective operations of {@code EObject} on a dynamic model, and what happens when an
 * operation call fails (#459).
 *
 * <p>Ecore declares {@code eClass}, {@code eContainer}, {@code eIsSet} and their siblings as
 * {@code EOperation}s with no implementation EMF's {@code eInvoke} can reach: the engine calls
 * the Java method of the same name instead. Whatever a call does, it is reported through the
 * diagnostics rather than thrown out of {@code evaluate}.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
class OclEObjectOperationsTest {

	private static final String NS = "http://example.org/m2x/eobject";

	private EPackage pkg;
	private EClass shelfClass;
	private EClass bookClass;
	private EAttribute titleAttribute;
	private OclEngine engine;

	@BeforeEach
	void setUp() {
		pkg = EcoreFactory.eINSTANCE.createEPackage();
		pkg.setName("shelf");
		pkg.setNsURI(NS);
		pkg.setNsPrefix("shelf");

		bookClass = EcoreFactory.eINSTANCE.createEClass();
		bookClass.setName("Book");
		titleAttribute = EcoreFactory.eINSTANCE.createEAttribute();
		titleAttribute.setName("title");
		titleAttribute.setEType(EcorePackage.Literals.ESTRING);
		titleAttribute.setUnsettable(true);
		bookClass.getEStructuralFeatures().add(titleAttribute);
		// declared, and nothing implements it: EMF has no body to invoke for a dynamic class
		EOperation shout = EcoreFactory.eINSTANCE.createEOperation();
		shout.setName("shout");
		shout.setEType(EcorePackage.Literals.ESTRING);
		bookClass.getEOperations().add(shout);

		shelfClass = EcoreFactory.eINSTANCE.createEClass();
		shelfClass.setName("Shelf");
		EReference books = EcoreFactory.eINSTANCE.createEReference();
		books.setName("books");
		books.setEType(bookClass);
		books.setContainment(true);
		books.setUpperBound(-1);
		shelfClass.getEStructuralFeatures().add(books);

		pkg.getEClassifiers().add(bookClass);
		pkg.getEClassifiers().add(shelfClass);

		EPackage.Registry registry = new EPackageRegistryImpl();
		registry.put(NS, pkg);
		engine = OclEngines.create(new OclParserSupport(registry));
	}

	@Test
	@DisplayName("eClass() answers the class of a dynamic object")
	void eClass_answersTheClass() throws OclParseException {
		assertEquals(bookClass, eval("self.eClass()", newBook("Dune")));
	}

	@Test
	@DisplayName("eContainer() and eContainingFeature() answer where the object sits")
	void eContainer_answersTheContainer() throws OclParseException {
		EObject shelf = EcoreUtil.create(shelfClass);
		EObject book = newBook("Dune");
		books(shelf).add(book);

		assertEquals(shelf, eval("self.eContainer()", book));
		assertEquals("books", eval("self.eContainingFeature().name", book));
	}

	@Test
	@DisplayName("eContents() answers the contained objects")
	void eContents_answersTheContents() throws OclParseException {
		EObject shelf = EcoreUtil.create(shelfClass);
		books(shelf).add(newBook("Dune"));

		Object contents = eval("self.eContents()", shelf);
		assertTrue(contents instanceof Collection<?>, () -> "got " + contents);
		assertEquals(1, ((Collection<?>) contents).size());
		assertEquals(1, eval("self.eAllContents()->size()", shelf));
	}

	@Test
	@DisplayName("eIsSet() tells an unset attribute from one holding its default")
	void eIsSet_tellsAnUnsetValueFromADefault() throws OclParseException {
		EObject unset = EcoreUtil.create(bookClass);
		EObject set = newBook("Dune");

		// both read as the default; only eIsSet says which one stated it
		assertNull(eval("self.eGet(self.eClass().eAllStructuralFeatures->first())", unset));
		assertEquals(Boolean.FALSE,
				eval("self.eIsSet(self.eClass().eAllStructuralFeatures->first())", unset));
		assertEquals(Boolean.TRUE,
				eval("self.eIsSet(self.eClass().eAllStructuralFeatures->first())", set));
	}

	@Test
	@DisplayName("eSet() and eUnset() write and clear a feature")
	void eSetAndEUnset_writeTheFeature() throws OclParseException {
		EObject book = newBook("Dune");

		eval("self.eSet(self.eClass().eAllStructuralFeatures->first(), 'Messiah')", book);
		assertEquals("Messiah", book.eGet(titleAttribute));

		eval("self.eUnset(self.eClass().eAllStructuralFeatures->first())", book);
		assertEquals(Boolean.FALSE, book.eIsSet(titleAttribute));
	}

	@Test
	@DisplayName("a feature of another class is reported, not thrown")
	void aForeignFeature_isReported() throws OclParseException {
		// the containment reference of Shelf, handed in as a value: no feature of a Book
		OclResult result = engine.evaluateWithDiagnostics(
				engine.parse("self.eGet(foreign)", bookClass),
				new OclContext(newBook("Dune"), null,
						Map.of("foreign", shelfClass.getEStructuralFeature("books")), null),
				engine.getDefaultOptions());

		assertHasError(result, "eGet");
	}

	@Test
	@DisplayName("an operation the model declares and nothing implements is reported, not thrown")
	void anOperationWithoutABody_isReported() throws OclParseException {
		OclResult result = evalWithDiagnostics("self.shout()", newBook("Dune"));

		assertHasError(result, "shout");
	}

	// ---- helpers ----

	private Object eval(String expression, EObject self) throws OclParseException {
		return engine.evaluate(engine.parse(expression, self.eClass()), OclContext.of(self));
	}

	private OclResult evalWithDiagnostics(String expression, EObject self) throws OclParseException {
		return engine.evaluateWithDiagnostics(engine.parse(expression, self.eClass()),
				OclContext.of(self), engine.getDefaultOptions());
	}

	private static void assertHasError(OclResult result, String fragment) {
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getSeverity() == Diagnostic.ERROR
				&& d.getMessage().contains(fragment)),
				() -> "expected an ERROR naming '" + fragment + "', got "
						+ result.diagnostics().stream().map(Diagnostic::getMessage).toList());
	}

	private EObject newBook(String title) {
		EObject book = EcoreUtil.create(bookClass);
		book.eSet(titleAttribute, title);
		return book;
	}

	@SuppressWarnings("unchecked")
	private java.util.List<EObject> books(EObject shelf) {
		return (java.util.List<EObject>) shelf.eGet(shelfClass.getEStructuralFeature("books"));
	}
}
