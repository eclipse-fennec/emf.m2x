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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An {@code invalid} a {@code let} or a {@code var} binds is reported where the variable is
 * read as a value, not where it is produced (#461).
 *
 * <p>{@code var r : Real := text.toReal()} and then {@code if r.oclIsInvalid() then … else r
 * endif} is how a text that may not be a number is converted without converting it twice. A
 * body that does no more than test the value has handled it, and the run reports nothing.
 */
class QvtoBoundInvalidTest extends AbstractQvtoEngineTest {

	@Test
	@DisplayName("#461: a let whose body only tests the invalid with oclIsInvalid() is quiet")
	void letTestedWithOclIsInvalid() throws QvtoParseException {
		QvtoExecutionResult result = execute("""
				transformation T();
				query toRealOr(text : String, fallback : Real) : Real {
				    return let r : Real = text.toReal() in
				        if r.oclIsInvalid() then fallback else r endif;
				}
				main() {
				    log('north=' + toRealOr('north', -1.0).repr());
				    log('7.5=' + toRealOr('7.5', -1.0).repr());
				}
				""");

		assertEquals(List.of("north=-1.0", "7.5=7.5"), logs(result));
		assertQuiet(result);
	}

	@Test
	@DisplayName("#461: oclIsUndefined() on the let variable absorbs the invalid too")
	void letTestedWithOclIsUndefined() throws QvtoParseException {
		QvtoExecutionResult result = execute("""
				transformation T();
				main() {
				    log(let r : Real = 'north'.toReal() in
				        if r.oclIsUndefined() then 'no number' else r.repr() endif);
				}
				""");

		assertEquals(List.of("no number"), logs(result));
		assertQuiet(result);
	}

	@Test
	@DisplayName("#461: a let variable used as a value is still reported")
	void letUsedAsAValue() throws QvtoParseException {
		QvtoExecutionResult result = execute("""
				transformation T();
				main() {
				    log(let r : Real = 'north'.toReal() in (r + 1).repr());
				}
				""");

		assertTrue(result.diagnostics().stream()
				.anyMatch(d -> d.getSeverity() == Diagnostic.WARNING
						&& d.getMessage().endsWith("'toReal' on 'north' is invalid")),
				() -> "an invalid that reaches a result is reported: " + messages(result));
	}

	// --- the imperative form: var ---

	@Test
	@DisplayName("#461: a var the block only tests with oclIsInvalid() is quiet")
	void varTestedWithOclIsInvalid() throws QvtoParseException {
		QvtoExecutionResult result = execute("""
				transformation T();
				main() {
				    var r : Real := 'north'.toReal();
				    if r.oclIsInvalid() then { log('no number'); } else { log(r.repr()); } endif;
				}
				""");

		assertEquals(List.of("no number"), logs(result));
		assertQuiet(result);
	}

	@Test
	@DisplayName("#461: a var a query tests and returns is quiet where the test answers")
	void varTestedInAQuery() throws QvtoParseException {
		QvtoExecutionResult result = execute("""
				transformation T();
				query toRealOr(text : String, fallback : Real) : Real {
				    var r : Real := text.toReal();
				    return if r.oclIsInvalid() then fallback else r endif;
				}
				main() {
				    log('north=' + toRealOr('north', -1.0).repr());
				    log('7.5=' + toRealOr('7.5', -1.0).repr());
				}
				""");

		assertEquals(List.of("north=-1.0", "7.5=7.5"), logs(result));
		assertQuiet(result);
	}

	@Test
	@DisplayName("#461: a var used as a value is reported, at the use")
	void varUsedAsAValue() throws QvtoParseException {
		QvtoExecutionResult result = execute("""
				transformation T();
				main() {
				    var r : Real := 'north'.toReal();
				    log(r.repr());
				}
				""");

		assertEquals(List.of("test:4:8 'toReal' on 'north' is invalid"), warnings(result));
	}

	@Test
	@DisplayName("#461: a var given another value before it is read is quiet")
	void varReassignedBeforeItIsRead() throws QvtoParseException {
		QvtoExecutionResult result = execute("""
				transformation T();
				main() {
				    var r : Real := 'north'.toReal();
				    r := 2.0;
				    log(r.repr());
				}
				""");

		assertEquals(List.of("2.0"), logs(result));
		assertQuiet(result);
	}

	private static void assertQuiet(QvtoExecutionResult result) {
		assertEquals(List.of(), warnings(result));
	}

	private static List<String> warnings(QvtoExecutionResult result) {
		return result.diagnostics().stream()
				.filter(d -> d.getSeverity() >= Diagnostic.WARNING)
				.map(Diagnostic::getMessage).toList();
	}

	private static List<String> messages(QvtoExecutionResult result) {
		return result.diagnostics().stream().map(Diagnostic::getMessage).toList();
	}

	private static List<String> logs(QvtoExecutionResult result) {
		return messages(result).stream()
				.filter(m -> m.startsWith("log: "))
				.map(m -> m.substring("log: ".length()))
				.toList();
	}
}
