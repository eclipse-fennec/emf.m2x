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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.tests.AbstractQvtoEngineTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * End-to-end tests for {@code tag} and {@code typedef} (§8.1.16, §8.4).
 *
 * <p>{@code tag "alias"} creates an alternative name for a class or property.
 * {@code typedef} defines a type alias for a complex type (deprecated per §8.2.2.23).
 *
 * <p>Eclipse reference: {@code simpletag/simpletag.qvto},
 * {@code simplerename/simplerename.qvto}
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
class QvtoE2eTagTypedefTest extends AbstractQvtoEngineTest {

	// ==== P7-06: Tag & Typedef (§8.1.16, §8.4) ====

	@Test
	void tag_parsesSuccessfully() throws Exception {
		// §8.4: tag declaration is parsed without error
		// tag "alias" ScopedName = expression;
		assertDoesNotThrow(() -> parse("""
				modeltype ECORE uses 'http://www.eclipse.org/emf/2002/Ecore';
				transformation test(in m : ECORE) {
				    tag "alias" ecore::EPackage::name = 'pkgName';
				    main() {
				        log('parsed');
				    }
				}
				"""));
	}

	@Test
	void tag_multipleDeclarations() throws Exception {
		// §8.4: multiple tag declarations in one transformation
		assertDoesNotThrow(() -> parse("""
				modeltype ECORE uses 'http://www.eclipse.org/emf/2002/Ecore';
				transformation test(in m : ECORE) {
				    tag "alias" ecore::EPackage::name = 'pkgName';
				    tag "alias" ecore::EClass::name = 'clsName';
				    main() {
				        log('parsed');
				    }
				}
				"""));
	}

	@Test
	void typedef_parsesSuccessfully() throws Exception {
		// §8.1.16: typedef defines a type alias
		// typedef PersonInfo = Tuple{name:String, phone:String};
		assertDoesNotThrow(() -> parse("""
				transformation test() {
				    typedef PersonName = String;
				    main() {
				        log('parsed');
				    }
				}
				"""));
	}

	@Test
	void typedef_tupleAlias() throws Exception {
		// §8.1.16: typedef for a Tuple type
		assertDoesNotThrow(() -> parse("""
				transformation test() {
				    typedef PersonInfo = Tuple(name:String, age:Integer);
				    main() {
				        log('parsed');
				    }
				}
				"""));
	}

	@Test
	void typedef_usedAsVariableType() throws Exception {
		// §8.1.16: typedef alias can be used as a type in variable declarations
		QvtoExecutionResult result = execute("""
				transformation test() {
				    typedef PersonName = String;
				    main() {
				        var name : PersonName := 'John';
				        log(name);
				    }
				}
				""");
		assertSuccess(result);
		assertLogged(result, "John");
	}

	@Test
	void tag_aliasUsedInObjectInit() throws Exception {
		// §8.1.16 + Eclipse simpletag.qvto:
		// tag "alias" creates alternative property name usable in object initialization
		// tag "alias" EPackage::name = 'pkgName'; → object EPackage { pkgName := 'foo' }
		QvtoExecutionResult result = execute("""
				modeltype ECORE uses 'http://www.eclipse.org/emf/2002/Ecore';
				transformation test(in m : ECORE) {
				    tag "alias" ecore::EPackage::name = 'pkgName';
				    main() {
				        var p := object ecore::EPackage {
				            pkgName := 'myPackage';
				        };
				        log(p.name);
				    }
				}
				""");
		assertSuccess(result);
		assertLogged(result, "myPackage");
	}

	// ==== #499: a declaration at compilation-unit level, in the declaration form ====

	@Test
	@DisplayName("a unit-level typedef resolves where it stands after its use (#499)")
	void typedefAtUnitLevel_afterItsUse_resolves() throws Exception {
		// §8.4.7 <topLevel> ::= <import>* <unit_element>*, and a unit_element is a typedef as
		// much as a transformation: declaration order is not part of the grammar. A typedef in
		// the braces is pre-registered and may follow its use; at unit level it could not.
		QvtoExecutionResult result = execute("""
				transformation test();
				main() {
				    var name : PersonName := 'John';
				    log(name);
				}
				typedef PersonName = String;
				""");
		assertSuccess(result);
		assertLogged(result, "John");
	}

	@Test
	@DisplayName("a unit-level typedef before its use keeps resolving")
	void typedefAtUnitLevel_beforeItsUse_resolves() throws Exception {
		QvtoExecutionResult result = execute("""
				transformation test();
				typedef PersonName = String;
				main() {
				    var name : PersonName := 'John';
				    log(name);
				}
				""");
		assertSuccess(result);
		assertLogged(result, "John");
	}

	@Test
	@DisplayName("a unit-level intermediate class after its use already resolved, and still does")
	void intermediateClassAtUnitLevel_afterItsUse_resolves() throws Exception {
		QvtoExecutionResult result = execute("""
				transformation test();
				main() {
				    var a := object Tmp { label := 'l'; };
				    log(a.label);
				}
				intermediate class Tmp { label : String; }
				""");
		assertSuccess(result);
		assertLogged(result, "l");
	}

	@Test
	@DisplayName("a unit-level helper after its use already resolved, and still does")
	void helperAtUnitLevel_afterItsUse_resolves() throws Exception {
		QvtoExecutionResult result = execute("""
				transformation test();
				main() { log(greet()); }
				helper greet() : String { return 'hi'; }
				""");
		assertSuccess(result);
		assertLogged(result, "hi");
	}

	// ==== #499: a unit-level declaration beside a braced transformation ====

	@Test
	@DisplayName("a unit-level typedef below a braced transformation is seen in the braces (#499)")
	void typedefBesideBracedTransformation_afterIt_resolves() throws Exception {
		// §8.4.7 <topLevel> ::= <import>* <unit_element>*, and <unit_element> holds a
		// transformation and a typedef alike: a braced transformation with module elements beside
		// it is well-formed. A unit-level helper is already the transformation's own, so a
		// unit-level typedef is too, wherever it stands.
		QvtoExecutionResult result = execute("""
				transformation test() {
				    main() {
				        var name : PersonName := 'John';
				        log(name);
				    }
				}
				typedef PersonName = String;
				""");
		assertSuccess(result);
		assertLogged(result, "John");
	}

	@Test
	@DisplayName("a unit-level typedef above a braced transformation is seen in the braces")
	void typedefBesideBracedTransformation_beforeIt_resolves() throws Exception {
		QvtoExecutionResult result = execute("""
				typedef PersonName = String;
				transformation test() {
				    main() {
				        var name : PersonName := 'John';
				        log(name);
				    }
				}
				""");
		assertSuccess(result);
		assertLogged(result, "John");
	}

	@Test
	@DisplayName("a unit-level intermediate class above a braced transformation is seen in it")
	void intermediateClassBesideBracedTransformation_beforeIt_resolves() throws Exception {
		// the second script of the issue, word for word
		QvtoExecutionResult result = execute("""
				intermediate class Tmp { label : String; }
				transformation test() {
				    main() {
				        var a := object Tmp { label := 'l'; };
				        log(a.label);
				    }
				}
				""");
		assertSuccess(result);
		assertLogged(result, "l");
	}

	@Test
	@DisplayName("a unit-level intermediate class below a braced transformation is seen in it")
	void intermediateClassBesideBracedTransformation_afterIt_resolves() throws Exception {
		QvtoExecutionResult result = execute("""
				transformation test() {
				    main() {
				        var a := object Tmp { label := 'l'; };
				        log(a.label);
				    }
				}
				intermediate class Tmp { label : String; }
				""");
		assertSuccess(result);
		assertLogged(result, "l");
	}

	@Test
	@DisplayName("a unit-level helper below a braced transformation keeps working")
	void helperBesideBracedTransformation_afterIt_resolves() throws Exception {
		// what already worked before #499, and the reason a unit-level declaration is taken to be
		// the transformation's own rather than the mixed form being refused
		QvtoExecutionResult result = execute("""
				transformation test() {
				    main() { log(greet()); }
				}
				helper greet() : String { return 'hi'; }
				""");
		assertSuccess(result);
		assertLogged(result, "hi");
	}

	@Test
	@DisplayName("a unit-level helper above a braced transformation keeps working")
	void helperBesideBracedTransformation_beforeIt_resolves() throws Exception {
		QvtoExecutionResult result = execute("""
				helper greet() : String { return 'hi'; }
				transformation test() {
				    main() { log(greet()); }
				}
				""");
		assertSuccess(result);
		assertLogged(result, "hi");
	}

	// ==== A typedef in a library's braces, found with #499 ====

	@Test
	@DisplayName("a typedef in a library's braces may follow its use")
	void typedefInLibraryBraces_afterItsUse_resolves() {
		// §8.4.7 <library> ::= 'library' … <module_element>*: a library's braces hold the same
		// module elements a transformation's do, and the pre-pass that frees a typedef of its
		// position runs for a transformation.
		assertDoesNotThrow(() -> parse("""
				library L {
				    helper greet() : String {
				        var name : PersonName := 'John';
				        return name;
				    }
				    typedef PersonName = String;
				}
				"""));
	}

	@Test
	@DisplayName("a typedef in a library's braces before its use keeps resolving")
	void typedefInLibraryBraces_beforeItsUse_resolves() {
		assertDoesNotThrow(() -> parse("""
				library L {
				    typedef PersonName = String;
				    helper greet() : String {
				        var name : PersonName := 'John';
				        return name;
				    }
				}
				"""));
	}

	// ---- Helpers ----

	private static void assertSuccess(QvtoExecutionResult result) {
		assertNotNull(result);
		assertTrue(result.isSuccess(), () -> "Diagnostics: " + result.diagnostics());
	}

	private static void assertLogged(QvtoExecutionResult result, String expected) {
		boolean found = result.diagnostics().stream()
				.anyMatch(d -> d.getMessage().contains(expected));
		assertTrue(found, "Expected log containing '" + expected
				+ "' but diagnostics were: " + result.diagnostics());
	}
}
