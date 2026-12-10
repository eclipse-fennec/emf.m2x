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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.EParameter;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EPackageRegistryImpl;
import org.eclipse.fennec.m2x.model.ocl.Constraint;
import org.eclipse.fennec.m2x.model.ocl.OclExpression;
import org.eclipse.fennec.m2x.model.ocl.OperationCallExp;
import org.eclipse.fennec.m2x.ocl.api.CompleteOclContribution;
import org.eclipse.fennec.m2x.ocl.api.OclContext;
import org.eclipse.fennec.m2x.ocl.api.OclEngine;
import org.eclipse.fennec.m2x.ocl.api.OclInvalid;
import org.eclipse.fennec.m2x.ocl.api.OclParseException;
import org.eclipse.fennec.m2x.ocl.engine.OclEngines;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An operation the metamodel overloads is chosen by its name and the types of the arguments
 * (#460).
 *
 * <p>Ecore declares {@code EClass::getEStructuralFeature(EInt)} and
 * {@code EClass::getEStructuralFeature(EString)}; overloads like these are ordinary in
 * generated metamodels, and which of them a call means is decided by what it is called with.
 */
class OclOverloadedOperationTest {

	private static final String NS = "http://example.org/m2x/overload";

	private EClass gauge;
	private EClass pickerClass;
	private EPackage pkg;
	private OclEngine engine;

	@BeforeEach
	void setUp() {
		gauge = EcoreFactory.eINSTANCE.createEClass();
		gauge.setName("Gauge");
		EAttribute name = EcoreFactory.eINSTANCE.createEAttribute();
		name.setName("name");
		name.setEType(EcorePackage.Literals.ESTRING);
		gauge.getEStructuralFeatures().add(name);

		// pick(Integer) and pick(Real) — an Integer argument fits both (§11.5.1)
		pickerClass = EcoreFactory.eINSTANCE.createEClass();
		pickerClass.setName("Picker");
		pickerClass.getEOperations().add(picker("pick", EcorePackage.Literals.EINT,
				EcorePackage.Literals.ESTRING));
		pickerClass.getEOperations().add(picker("pick", EcorePackage.Literals.EDOUBLE,
				EcorePackage.Literals.EINT));

		pkg = EcoreFactory.eINSTANCE.createEPackage();
		pkg.setName("overload");
		pkg.setNsURI(NS);
		pkg.setNsPrefix("overload");
		pkg.getEClassifiers().add(gauge);
		pkg.getEClassifiers().add(pickerClass);

		EPackage.Registry registry = new EPackageRegistryImpl();
		registry.put(NS, pkg);
		registry.put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
		engine = OclEngines.create(new OclParserSupport(registry));
	}

	private static EOperation picker(String name, org.eclipse.emf.ecore.EClassifier parameterType,
			org.eclipse.emf.ecore.EClassifier returnType) {
		EOperation operation = EcoreFactory.eINSTANCE.createEOperation();
		operation.setName(name);
		operation.setEType(returnType);
		EParameter parameter = EcoreFactory.eINSTANCE.createEParameter();
		parameter.setName("x");
		parameter.setEType(parameterType);
		operation.getEParameters().add(parameter);
		return operation;
	}

	/** The operation the parser resolved the outermost call to. */
	private EOperation resolved(String expression, EClass contextType) throws OclParseException {
		OclExpression parsed = engine.parse(expression, contextType);
		return ((OperationCallExp) parsed).getReferredOperation();
	}

	@Test
	@DisplayName("#460: the String overload of getEStructuralFeature answers")
	void stringOverloadAnswers() throws OclParseException {
		assertEquals("name", engine.evaluate("self.getEStructuralFeature('name').name",
				OclContext.of(gauge)));
	}

	@Test
	@DisplayName("#460: the Integer overload is the one an Integer argument picks")
	void integerOverloadIsPickedByAnIntegerArgument() throws OclParseException {
		EOperation operation = resolved("self.getEStructuralFeature(0)",
				EcorePackage.Literals.ECLASS);
		assertEquals(EcorePackage.Literals.EINT,
				operation.getEParameters().get(0).getEType());
	}

	@Test
	@DisplayName("#460: where several overloads fit, the most specific one is taken")
	void theMostSpecificOverloadIsTaken() throws OclParseException {
		// an Integer conforms to Real as well (§11.5.1), so pick(Real) fits too
		EOperation operation = resolved("self.pick(1)", pickerClass);
		assertEquals(EcorePackage.Literals.EINT, operation.getEParameters().get(0).getEType());
	}

	@Test
	@DisplayName("#460: a Real argument picks the Real overload")
	void aRealArgumentPicksTheRealOverload() throws OclParseException {
		EOperation operation = resolved("self.pick(1.5)", pickerClass);
		assertEquals(EcorePackage.Literals.EDOUBLE, operation.getEParameters().get(0).getEType());
	}

	@Test
	@DisplayName("#460: a call that fits no overload names the candidates")
	void aCallFittingNoOverloadNamesTheCandidates() {
		OclParseException rejected = assertThrows(OclParseException.class,
				() -> engine.parse("self.pick(true)", pickerClass));
		assertTrue(rejected.getMessage().contains(
				"No operation pick(Boolean) on Picker; candidates: pick(Integer), pick(Real)"),
				rejected.getMessage());
	}

	@Test
	@DisplayName("#460: a source the parser knows no type for is resolved by the value")
	void aSourceOfUnknownTypeIsResolvedByTheValue() throws OclParseException {
		// the type of an external variable is known at evaluation, not at parse
		OclExpression parsed = engine.parse("c.getEStructuralFeature('name').name",
				EcorePackage.Literals.ECLASS);
		assertEquals("name", engine.evaluate(parsed, OclContext.of(null, Map.of("c", gauge))));
	}

	@Test
	@DisplayName("#460: an Integer argument reaches an EInt parameter of a generated eInvoke")
	void anIntegerArgumentReachesAnEIntParameter() throws OclParseException {
		// an OCL Integer is a Long, and the generated eInvoke casts its argument to Integer
		assertEquals("name", engine.evaluate("self.getEStructuralFeature(0).name",
				OclContext.of(gauge)));
	}

	@Test
	@DisplayName("#460: a document's operation context binds to the overload it declares")
	void anOperationContextBindsToTheOverloadItDeclares() throws OclParseException {
		List<Constraint> constraints = engine.parseDocument("""
				package overload
				context Picker::pick(x : Real) : Integer
				  body: 1
				endpackage
				""");

		assertEquals(1, constraints.size());
		assertEquals(EcorePackage.Literals.EDOUBLE,
				constraints.get(0).getContextOperation().getEParameters().get(0).getEType());
	}

	@Test
	@DisplayName("#460: each overload's body answers the call that means it")
	void eachOverloadHasItsOwnBody() throws OclParseException {
		engine.loadDocument("""
				package overload
				context Picker::pick(x : Integer) : String
				  body: 'by Integer'
				context Picker::pick(x : Real) : Integer
				  body: 42
				endpackage
				""");
		EObject picker = pkg.getEFactoryInstance().create(pickerClass);

		assertEquals("by Integer", engine.evaluate("self.pick(1)", OclContext.of(picker)));
		assertEquals(42, engine.evaluate("self.pick(1.5)", OclContext.of(picker)));
	}

	@Test
	@DisplayName("#460: a body answers the overload it declares and no other")
	void aBodyAnswersTheOverloadItDeclares() throws OclParseException {
		engine.loadDocument("""
				package overload
				context Picker::pick(x : Real) : Integer
				  body: 42
				endpackage
				""");
		EObject picker = pkg.getEFactoryInstance().create(pickerClass);

		assertEquals(42, engine.evaluate("self.pick(1.5)", OclContext.of(picker)));
		assertSame(OclInvalid.INSTANCE, engine.evaluate("self.pick(1)", OclContext.of(picker)),
				"pick(Integer) has no body, and a dynamic class has no implementation either");
	}

	@Test
	@DisplayName("#460: unregistering one overload's document leaves the other's body")
	void unregisteringOneDocumentLeavesTheOtherBody() throws OclParseException {
		CompleteOclContribution byInteger = contribution("mem:/integer.ocl", """
				package overload
				context Picker::pick(x : Integer) : String
				  body: 'by Integer'
				endpackage
				""");
		CompleteOclContribution byReal = contribution("mem:/real.ocl", """
				package overload
				context Picker::pick(x : Real) : Integer
				  body: 42
				endpackage
				""");
		engine.registerCompleteOclDocument(byInteger);
		engine.registerCompleteOclDocument(byReal);

		engine.unregisterCompleteOclDocument(byReal);

		EObject picker = pkg.getEFactoryInstance().create(pickerClass);
		assertEquals("by Integer", engine.evaluate("self.pick(1)", OclContext.of(picker)));
	}

	@Test
	@DisplayName("#460: a single declaration still reports the argument that does not fit")
	void aSingleDeclarationReportsTheArgument() {
		OclParseException rejected = assertThrows(OclParseException.class,
				() -> engine.parse("self.getEStructuralFeature(true)", EcorePackage.Literals.ECLASS));
		assertTrue(rejected.getMessage().contains("getEStructuralFeature"), rejected.getMessage());
	}

	private static CompleteOclContribution contribution(String uri, String text) {
		return new CompleteOclContribution() {

			@Override
			public URI getDocumentUri() {
				return URI.createURI(uri);
			}

			@Override
			public String getDocumentText() {
				return text;
			}
		};
	}
}
