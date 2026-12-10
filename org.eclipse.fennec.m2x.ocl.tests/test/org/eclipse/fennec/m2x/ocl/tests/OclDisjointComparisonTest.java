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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.fennec.m2x.model.ocl.OclFactory;
import org.eclipse.fennec.m2x.model.ocl.OperationCallExp;
import org.eclipse.fennec.m2x.ocl.api.OclParseException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A comparison of two types that share no value is a constant (#452): {@code =} is always false
 * and {@code <>} always true, whatever the model holds. The comparison is legal OCL — {@code =}
 * is defined on {@code OclAny} (§11.3.1) — so it is a WARNING, not an error.
 *
 * <p>Enumeration values print as their names and model files show them as {@code status="SENIOR"},
 * so {@code self.status = 'SENIOR'} is the mistake this warns about.
 */
class OclDisjointComparisonTest extends AbstractOclTest {

	private static final String SHARE_NO_VALUE = "; the two types share no value, the result is always ";

	/** The warnings {@code validate} reports for an expression parsed against Person. */
	private static List<String> warnings(String expression) throws OclParseException {
		return engine.validate(engine.parse(expression, personClass), personClass).stream()
				.filter(d -> d.getSeverity() == Diagnostic.WARNING)
				.map(Diagnostic::getMessage)
				.toList();
	}

	/** The diagnostics of any severity, for an expression that has to pass without one. */
	private static List<String> diagnostics(String expression) throws OclParseException {
		return engine.validate(engine.parse(expression, personClass), personClass).stream()
				.map(Diagnostic::getMessage)
				.toList();
	}

	@Test
	@DisplayName("#452: an enumeration compared with a String is a warning, with the literal as a hint")
	void anEnumerationComparedWithAString() throws OclParseException {
		assertEquals(List.of("'=' compares company::Status with String" + SHARE_NO_VALUE
				+ "false. Did you mean Status::SENIOR?"), warnings("self.status = 'SENIOR'"));
	}

	@Test
	@DisplayName("#452: <> on the same two types is always true")
	void anEnumerationDifferentFromAString() throws OclParseException {
		assertEquals(List.of("'<>' compares company::Status with String" + SHARE_NO_VALUE
				+ "true. Did you mean Status::SENIOR?"), warnings("self.status <> 'SENIOR'"));
	}

	@Test
	@DisplayName("#452: the hint is left out where the text names no literal of the enumeration")
	void aStringThatNamesNoLiteral() throws OclParseException {
		assertEquals(List.of("'=' compares company::Status with String" + SHARE_NO_VALUE + "false."),
				warnings("self.status = 'RETIRED'"));
	}

	@Test
	@DisplayName("#452: the comparison the author meant is not warned about")
	void anEnumerationComparedWithItsLiteral() throws OclParseException {
		assertEquals(List.of(), diagnostics("self.status = Status::SENIOR"));
	}

	@Test
	@DisplayName("#452: a String compared with an Integer")
	void aStringComparedWithAnInteger() throws OclParseException {
		assertEquals(List.of("'=' compares String with Integer" + SHARE_NO_VALUE + "false."),
				warnings("self.name = 1"));
	}

	@Test
	@DisplayName("#452: numbers compare — an Integer conforms to Real (§11.5.4)")
	void numbersAreNotDisjoint() throws OclParseException {
		assertEquals(List.of(), diagnostics("self.age = 1.5"));
	}

	@Test
	@DisplayName("#452: null conforms to every type, and is no warning")
	void nullIsNotDisjoint() throws OclParseException {
		assertEquals(List.of(), diagnostics("self.status = null"));
	}

	@Test
	@DisplayName("#452: two classes may have a common subclass, so they are left alone")
	void twoClassesAreNotDisjoint() throws OclParseException {
		assertEquals(List.of(), diagnostics("self.employer = self"));
	}

	@Test
	@DisplayName("#452: a type the parser does not know decides nothing")
	void anUnknownTypeIsNotDisjoint() {
		OperationCallExp equals = OclFactory.eINSTANCE.createOperationCallExp();
		equals.setName("=");
		equals.setOwnedSource(OclFactory.eINSTANCE.createStringLiteralExp());
		equals.getOwnedArguments().add(OclFactory.eINSTANCE.createIntegerLiteralExp());

		assertEquals(List.of(), engine.validate(equals, personClass));
	}

	@Test
	@DisplayName("#452: a value of a type the collection cannot hold: includes, excludes, count")
	void aCollectionOfAnotherType() throws OclParseException {
		assertEquals(List.of("'includes' looks for a String in a collection of company::Status"
				+ SHARE_NO_VALUE + "false. Did you mean Status::SENIOR?"),
				warnings("Set{Status::SENIOR}->includes('SENIOR')"));
		assertEquals(List.of("'excludes' looks for a String in a collection of company::Status"
				+ SHARE_NO_VALUE + "true. Did you mean Status::SENIOR?"),
				warnings("Set{Status::SENIOR}->excludes('SENIOR')"));
		assertEquals(List.of("'count' looks for a String in a collection of company::Status"
				+ SHARE_NO_VALUE + "0. Did you mean Status::SENIOR?"),
				warnings("Set{Status::SENIOR}->count('SENIOR')"));
	}

	@Test
	@DisplayName("#452: indexOf of a value the collection cannot hold is always invalid")
	void indexOfAValueOfAnotherType() throws OclParseException {
		assertEquals(List.of("'indexOf' looks for a String in a collection of company::Status"
				+ SHARE_NO_VALUE + "invalid. Did you mean Status::SENIOR?"),
				warnings("Sequence{Status::SENIOR}->indexOf('SENIOR')"));
	}

	@Test
	@DisplayName("#452: String::indexOf takes a String, and is no collection lookup")
	void indexOfInAString() throws OclParseException {
		assertEquals(List.of(), diagnostics("self.name.indexOf('a')"));
	}

	@Test
	@DisplayName("#452: includesAll and excludesAll of a literal the collection cannot hold")
	void aLiteralOfAnotherType() throws OclParseException {
		assertEquals(List.of("'includesAll' looks for a String in a collection of company::Status"
				+ SHARE_NO_VALUE + "false. Did you mean Status::SENIOR?"),
				warnings("Set{Status::SENIOR}->includesAll(Set{'SENIOR'})"));
		assertEquals(List.of("'excludesAll' looks for a String in a collection of company::Status"
				+ SHARE_NO_VALUE + "true. Did you mean Status::SENIOR?"),
				warnings("Set{Status::SENIOR}->excludesAll(Set{'SENIOR'})"));
	}

	@Test
	@DisplayName("#452: an empty collection is included by every collection, whatever it holds")
	void anEmptyLiteralIsNoConstant() throws OclParseException {
		assertEquals(List.of(), diagnostics("Set{Status::SENIOR}->includesAll(Set{})"));
	}

	@Test
	@DisplayName("#452: includesAll of a collection that may be empty when it is read decides nothing")
	void aCollectionThatIsNotALiteral() throws OclParseException {
		assertEquals(List.of(), diagnostics(
				"Set{Status::SENIOR}->includesAll(self.employer.employees->collect(p | p.name))"));
	}

	@Test
	@DisplayName("#452: excludesAll holds for the empty collection too, so the literal is no condition")
	void excludesAllOfACollectionThatIsNotALiteral() throws OclParseException {
		// §11.7.1: c2->forAll(elem | self->excludes(elem)) — true of an empty c2 as well
		assertEquals(List.of("'excludesAll' looks for a String in a collection of company::Status"
				+ SHARE_NO_VALUE + "true."),
				warnings("Set{Status::SENIOR}->excludesAll(self.employer.employees->collect(p | p.name))"));
	}

	@Test
	@DisplayName("#452: a collection of the element's own type is not warned about")
	void aCollectionOfTheSameType() throws OclParseException {
		assertEquals(List.of(), diagnostics("Set{Status::SENIOR}->includes(self.status)"));
	}

	@Test
	@DisplayName("#452: the comparison stays legal OCL and keeps its value")
	void theComparisonIsStillEvaluated() throws OclParseException {
		EObject person = createPerson("Alice", 30, 50000.0, false);

		assertEquals(false, eval("self.status = 'SENIOR'", person));
		assertEquals(true, eval("self.status <> 'SENIOR'", person));
	}

	@Test
	@DisplayName("#452: the finding is a WARNING, so the expression still parses")
	void theFindingIsAWarning() throws OclParseException {
		List<Diagnostic> diagnostics = engine.validate(
				engine.parse("self.status = 'SENIOR'", personClass), personClass);

		assertEquals(1, diagnostics.size(), () -> "" + diagnostics);
		assertTrue(diagnostics.stream().allMatch(d -> d.getSeverity() == Diagnostic.WARNING),
				() -> "" + diagnostics);
	}
}
