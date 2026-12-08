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
package org.eclipse.fennec.m2x.qvto.tests.transformation;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.fennec.m2x.qvto.api.BasicQvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;
import org.eclipse.fennec.m2x.qvto.tests.AbstractQvtoEngineTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Well-formedness rules of QVT v1.3 §8.1.9, §8.1.11.2, §8.2.1.1, §8.2.1.10-12, §8.2.1.15 (#347).
 */
class QvtoWellFormednessSpecConformanceTest extends AbstractQvtoEngineTest {

	private static final String HEADER = """
			modeltype SRC uses 'http://test/source/1.0';
			modeltype TGT uses 'http://test/target/1.0';
			""";

	private static void assertRejected(String transformation, String message) {
		QvtoParseException failure = assertThrows(QvtoParseException.class, () -> parse(HEADER + transformation));
		assertTrue(failure.getErrors().stream().anyMatch(d -> d.getMessage().contains(message)),
				() -> "Expected '" + message + "' but got " + failure.getErrors());
	}

	private static QvtoExecutionResult run(String transformation) throws Exception {
		return executeWithExtents(HEADER + transformation,
				new BasicQvtoModelExtent(createSourceElement("a", 1)), emptyExtent());
	}

	@Test
	void twoEntryOperations_areAnError() {
		// §8.2.1.11: "no more than an entry operation"
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    main() { log('one'); }
				    main() { log('two'); }
				}
				""", "more than one entry operation");
	}

	@Test
	void anEntryWithParameters_isAnError() {
		// §8.2.1.11: the entry operation "has no parameters"
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    main(x : String) { log(x); }
				}
				""", "the entry operation has no parameters");
	}

	@Test
	void anAbstractTransformationWithAnEntry_isAnError() {
		// §8.2.1.1: "No entry operation should be defined"
		assertRejected("""
				abstract transformation test(in s : SRC, out t : TGT) {
				    main() { }
				}
				""", "an abstract transformation defines no entry operation");
	}

	@Test
	void aDisjunctionWithABody_isAnError() {
		// §8.2.1.15: disjunct->notEmpty() implies body = null
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    mapping SourceElement::a() : TargetElement { }
				    mapping SourceElement::d() : TargetElement disjuncts SourceElement::a { name := 'ignored'; }
				    main() { }
				}
				""", "has disjuncts and a body");
	}

	@Test
	void twoContextualOperationsOfOneSignature_areAnError() {
		// §8.2.1.10
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    query SourceElement::q(x : String) : String { return x; }
				    query SourceElement::q(y : String) : String { return y; }
				    main() { }
				}
				""", "operation 'q' is defined twice");
	}

	// ==== #501: a name declared twice at module level ====

	@Test
	@DisplayName("two non-contextual operations of one signature are an error (#501)")
	void twoNonContextualOperationsOfOneSignature_areAnError() {
		// §8.2.1.10 constrains contextual operations by name and context; a module-level helper
		// has no context, and the check keyed on having one, so the second declaration was taken
		// and the first silently won every call. Eclipse QVTo answers this with the module's own
		// context type (defineImperativeOperation) and reports the collision like any other.
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    helper greet() : String { return 'one'; }
				    helper greet() : String { return 'two'; }
				    main() { }
				}
				""", "'greet' is defined twice");
	}

	@Test
	@DisplayName("two non-contextual operations of one name and differing results are an error")
	void twoNonContextualOperationsOfOneNameAndDifferentResults_areAnError() {
		// the result type is no part of a signature (§8.2.1.10): these are one operation twice
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    helper greet() : String { return 'one'; }
				    helper greet() : Integer { return 2; }
				    main() { }
				}
				""", "'greet' is defined twice");
	}

	@Test
	@DisplayName("a non-contextual overload is not a duplicate")
	void aNonContextualOverload_isNotADuplicate() {
		// §8.2.1.10 tells two operations apart by their parameters, so these are two operations
		// and not one declared twice. Calling the second is a separate matter, and not one this
		// change touches: a call is checked against the first definition of its name and arity,
		// contextual or not, so pick(1) is reported as an argument of the wrong type. That is why
		// this parses only.
		assertDoesNotThrow(() -> parse(HEADER + """
				transformation test(in s : SRC, out t : TGT) {
				    helper pick(x : String) : String { return x; }
				    helper pick(x : Integer) : String { return 'int'; }
				    main() { }
				}
				"""));
	}

	@Test
	@DisplayName("a non-contextual overload of another arity is called as it was before")
	void aNonContextualOverloadOfAnotherArity_stillResolves() throws Exception {
		QvtoExecutionResult result = run("""
				transformation test(in s : SRC, out t : TGT) {
				    helper pick() : String { return 'none'; }
				    helper pick(x : String) : String { return 'one'; }
				    main() { log('both=' + pick() + pick('s')); }
				}
				""");
		assertNotNull(result);
		assertTrue(result.isSuccess(), () -> result.diagnostics().toString());
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains("both=noneone")),
				() -> result.diagnostics().toString());
	}

	@Test
	@DisplayName("a helper and a contextual operation of one name are not a duplicate")
	void aHelperBesideAContextualOperationOfOneName_isAccepted() throws Exception {
		// §8.2.1.10: a contextual operation's symbol goes into the namespace of its context as
		// well as the module's, so these two are told apart by the context
		QvtoExecutionResult result = run("""
				transformation test(in s : SRC, out t : TGT) {
				    helper label() : String { return 'module'; }
				    helper SourceElement::label() : String { return 'element'; }
				    main() {
				        var e := s.rootObjects()->first().oclAsType(SourceElement);
				        log('both=' + label() + e.label());
				    }
				}
				""");
		assertNotNull(result);
		assertTrue(result.isSuccess(), () -> result.diagnostics().toString());
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains("both=moduleelement")),
				() -> result.diagnostics().toString());
	}

	@Test
	@DisplayName("a typedef declared twice is an error (#501)")
	void aTypedefDeclaredTwice_isAnError() {
		// §8.4.8.1: a type name is resolved against "a type definition existing at the level of
		// the current module", and "if the resolution rule provides more than one result, the
		// specification is erroneous". The second declaration simply overwrote the first.
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    typedef N = String;
				    typedef N = Integer;
				    main() { }
				}
				""", "'N' is declared twice");
	}

	@Test
	@DisplayName("a typedef declared twice at unit level is an error")
	void aTypedefDeclaredTwiceAtUnitLevel_isAnError() {
		assertRejected("""
				transformation test(in s : SRC, out t : TGT);
				typedef N = String;
				typedef N = Integer;
				main() { }
				""", "'N' is declared twice");
	}

	@Test
	@DisplayName("a typedef beside a braced transformation that declares the same name is an error")
	void aTypedefBesideABracedTransformationOfOneName_isAnError() {
		// §8.4.7, #499: an element at unit level is the transformation's own, so these two stand
		// at the level of one module
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    typedef N = String;
				    main() { }
				}
				typedef N = Integer;
				""", "'N' is declared twice");
	}

	@Test
	@DisplayName("an intermediate class declared twice is an error, not a merge (#501)")
	void anIntermediateClassDeclaredTwice_isAnError() {
		// the two declarations filled one shell, so 'Tmp' quietly had both features. Eclipse QVTo
		// reports this one as DuplicateClassifier.
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    intermediate class Tmp { a : String; }
				    intermediate class Tmp { b : String; }
				    main() { }
				}
				""", "'Tmp' is declared twice");
	}

	@Test
	@DisplayName("a typedef and an intermediate class of one name are an error")
	void aTypedefAndAnIntermediateClassOfOneName_areAnError() {
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    intermediate class N { a : String; }
				    typedef N = String;
				    main() { }
				}
				""", "'N' is declared twice");
	}

	@Test
	@DisplayName("an exception declared twice is an error")
	void anExceptionDeclaredTwice_isAnError() {
		assertRejected("""
				transformation test(in s : SRC, out t : TGT) {
				    exception Boom {}
				    exception Boom {}
				    main() { }
				}
				""", "'Boom' is declared twice");
	}

	@Test
	@DisplayName("a type declared twice in a library's braces is an error")
	void aTypeDeclaredTwiceInALibrary_isAnError() {
		QvtoParseException failure = assertThrows(QvtoParseException.class, () -> parse("""
				library L {
				    typedef N = String;
				    typedef N = Integer;
				}
				"""));
		assertTrue(failure.getErrors().stream().anyMatch(d -> d.getMessage().contains("'N' is declared twice")),
				() -> failure.getErrors().toString());
	}

	@Test
	@DisplayName("two type declarations of different names are accepted")
	void twoTypeDeclarationsOfDifferentNames_areAccepted() throws Exception {
		QvtoExecutionResult result = run("""
				transformation test(in s : SRC, out t : TGT) {
				    typedef N = String;
				    typedef M = Integer;
				    intermediate class Tmp { a : String; }
				    main() {
				        var n : N := 'n';
				        var o := object Tmp { a := n; };
				        log('ok=' + o.a);
				    }
				}
				""");
		assertNotNull(result);
		assertTrue(result.isSuccess(), () -> result.diagnostics().toString());
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains("ok=n")),
				() -> result.diagnostics().toString());
	}

	@Test
	void wellFormedOperations_pass() throws Exception {
		QvtoExecutionResult result = run("""
				transformation test(in s : SRC, out t : TGT) {
				    query SourceElement::q(x : String) : String { return x; }
				    query SourceElement::q(x : Integer) : String { return 'int'; }
				    mapping SourceElement::a() : TargetElement { name := 'a'; }
				    mapping SourceElement::d() : TargetElement disjuncts SourceElement::a;
				    main() {
				        var e := s.rootObjects()->first().oclAsType(SourceElement);
				        log('q=' + e.q('s') + ' d=' + e.map d().name);
				    }
				}
				""");
		assertNotNull(result);
		assertTrue(result.isSuccess(), () -> result.diagnostics().toString());
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains("q=s d=a")),
				() -> result.diagnostics().toString());
	}

	@Test
	void aQueryWithASideEffect_isReported() throws Exception {
		// §8.2.1.12: "A query has no side-effects"
		QvtoExecutionResult result = run("""
				transformation test(in s : SRC, out t : TGT) {
				    property counter : Integer = 0;
				    query count() : Integer { this.counter := 5; return counter; }
				    query pure() : Integer { var local := 1; return local; }
				    main() { log('c=' + count().repr() + ' p=' + pure().repr()); }
				}
				""");
		assertWarning(result, "query 'count' assigns 'counter': a query has no side effects");
		assertTrue(result.diagnostics().stream().noneMatch(d -> d.getMessage().contains("query 'pure'")),
				() -> result.diagnostics().toString());
	}

	@Test
	void changingAnInoutParameterInInit_isReported() throws Exception {
		// §8.1.11.2: "inout parameters may not be changed during the initialization section"
		QvtoExecutionResult result = run("""
				transformation test(in s : SRC, out t : TGT) {
				    mapping m(inout x : TargetElement) : TargetElement {
				        init { x.name := 'changed'; }
				        name := 'r';
				    }
				    main() {
				        var x := object TargetElement { name := 'orig'; };
				        map m(x);
				    }
				}
				""");
		assertWarning(result, "mapping 'm' changes the inout parameter's 'name' in its init section");
	}

	private static void assertWarning(QvtoExecutionResult result, String expected) {
		assertNotNull(result);
		assertTrue(result.diagnostics().stream()
				.anyMatch(d -> d.getSeverity() == Diagnostic.WARNING && d.getMessage().contains(expected)),
				() -> "Expected the warning '" + expected + "' but diagnostics were: " + result.diagnostics());
	}
}
