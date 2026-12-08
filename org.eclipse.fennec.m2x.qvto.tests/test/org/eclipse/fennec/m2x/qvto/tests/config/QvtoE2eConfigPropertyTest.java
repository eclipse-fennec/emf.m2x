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
package org.eclipse.fennec.m2x.qvto.tests.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionContext;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.api.QvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.tests.AbstractQvtoEngineTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * End-to-end tests for QVT-O configuration properties.
 * Tests cover String/Boolean/Integer config properties, default values,
 * and property access from mapping and helper bodies.
 */
class QvtoE2eConfigPropertyTest extends AbstractQvtoEngineTest {

	// ---- String configuration property ----

	@Test
	void configProperty_string_accessibleInMain() throws Exception {
		QvtoModelExtent outExtent = emptyExtent();
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(outExtent),
				Map.of("name", "TestValue"));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property name : String;
				    main() {
				        log(name);
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "TestValue");
	}

	// ---- Boolean configuration property ----

	@Test
	void configProperty_boolean_true() throws Exception {
		QvtoModelExtent outExtent = emptyExtent();
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(outExtent),
				Map.of("flag", true));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property flag : Boolean;
				    main() {
				        log(flag.toString());
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "true");
	}

	@Test
	void configProperty_boolean_false() throws Exception {
		QvtoModelExtent outExtent = emptyExtent();
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(outExtent),
				Map.of("flag", false));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property flag : Boolean;
				    main() {
				        log(flag.toString());
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "false");
	}

	// ---- Property used in mapping body ----

	@Test
	void configProperty_usedInMapping() throws Exception {
		QvtoModelExtent outExtent = emptyExtent();
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(outExtent),
				Map.of("prefix", "PRE"));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property prefix : String;
				    mapping createElem() : r : TargetElement {
				        r.name := prefix + '-element';
				    }
				    main() {
				        var elem := map createElem();
				        log(elem.name);
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "PRE-element");
	}

	// ---- Property used in helper ----

	@Test
	void configProperty_usedInHelper() throws Exception {
		QvtoModelExtent outExtent = emptyExtent();
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(outExtent),
				Map.of("multiplier", 3));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property multiplier : Integer;
				    helper scale(n : Integer) : Integer {
				        return n * multiplier;
				    }
				    main() {
				        log(scale(7).toString());
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "21");
	}

	// ---- Missing property (null/default) ----

	@Test
	void configProperty_missing_isNull() throws Exception {
		QvtoModelExtent outExtent = emptyExtent();
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(outExtent),
				Map.of());
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property name : String;
				    main() {
				        log(if name = null then 'null' else name endif);
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "null");
	}

	// ---- Multiple config properties ----

	@Test
	void configProperty_multiple() throws Exception {
		QvtoModelExtent outExtent = emptyExtent();
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(outExtent),
				Map.of("first", "A", "second", "B"));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property first : String;
				    configuration property second : String;
				    main() {
				        log(first + '-' + second);
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "A-B");
	}

	// ---- Config property in conditional ----

	@Test
	void configProperty_inConditional() throws Exception {
		QvtoModelExtent outExtent = emptyExtent();
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(outExtent),
				Map.of("debug", true));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property debug : Boolean;
				    main() {
				        if (debug) then {
				            log('debug-mode');
				        } endif;
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "debug-mode");
	}

	// ---- P2-13: Configuration Properties vertieft ----

	// §8.2.1.1: Integer config property with arithmetic
	@Test
	void configProperty_integer_arithmetic() throws Exception {
		QvtoModelExtent outExtent = emptyExtent();
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(outExtent),
				Map.of("limit", 100));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property limit : Integer;
				    main() {
				        var doubled := limit * 2;
				        log(doubled.toString());
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "200");
	}

	// §8.2.1.1 + Eclipse invalidConfigProp.qvto: Unset config properties are null/undefined
	@Test
	void configProperty_unset_isUndefined() throws Exception {
		QvtoModelExtent outExtent = emptyExtent();
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(outExtent),
				Map.of());
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property intProp : Integer;
				    configuration property boolProp : Boolean;
				    main() {
				        log(if intProp = null then 'int-null' else 'int-set' endif);
				        log(if boolProp = null then 'bool-null' else 'bool-set' endif);
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "int-null");
		assertLogged(result, "bool-null");
	}

	// ==== #443: an initial value on a configuration property ====

	@Test
	@DisplayName("the initial value is the value when the context supplies none (#443)")
	void configProperty_initialValue_usedWhenNothingIsSupplied() throws Exception {
		// §8.4.7 <property> ::= 'intermediate'? <property_key>+ <declarator> ';' and
		// <declarator> ::= <scoped_identifier> ':' <typespec> <init_part>?: the normative grammar
		// puts an initialiser within reach of every property, a configuration property included,
		// and §8.1.? loads configuration values "if available" — the initialiser says what the
		// value is when none is.
		QvtoExecutionContext ctx = QvtoExecutionContext.of(List.of(emptyExtent()), Map.of());
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property wanted : String = 'A';
				    main() {
				        log('value=' + wanted);
				        log('undefined=' + wanted.oclIsUndefined().toString());
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "value=A");
		assertLogged(result, "undefined=false");
	}

	@Test
	@DisplayName("a supplied value wins over the initial value")
	void configProperty_suppliedValue_winsOverTheInitialValue() throws Exception {
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(emptyExtent()), Map.of("wanted", "B"));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property wanted : String = 'A';
				    main() { log('value=' + wanted); }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "value=B");
	}

	@Test
	@DisplayName("the initial value holds inside an iterator body too")
	void configProperty_initialValue_insideAnIteratorBody() throws Exception {
		// the second line of the issue's script: the comparison was false there as well, and the
		// transformation that filters by such a property simply produced nothing
		QvtoExecutionContext ctx = QvtoExecutionContext.of(List.of(emptyExtent()), Map.of());
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property wanted : String = 'A';
				    main() {
				        log('kept=' + Sequence{'A', 'B', 'A'}->select(c | c = wanted)->size().toString());
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "kept=2");
	}

	@Test
	@DisplayName("the initial value is an expression, not only a literal")
	void configProperty_initialValue_isAnExpression() throws Exception {
		// <init_part> ::= <init_op> <expression> (§8.4.7)
		QvtoExecutionContext ctx = QvtoExecutionContext.of(List.of(emptyExtent()), Map.of());
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property wanted : String = 'A' + 'B';
				    main() { log('value=' + wanted); }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "value=AB");
	}

	@Test
	@DisplayName("an initial value on a non-String configuration property")
	void configProperty_initialValue_onAnIntegerProperty() throws Exception {
		QvtoExecutionContext ctx = QvtoExecutionContext.of(List.of(emptyExtent()), Map.of());
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property limit : Integer = 3;
				    main() { log('limit=' + (limit + 1).toString()); }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "limit=4");
	}

	@Test
	@DisplayName("a configuration property with no initial value and no supplied value stays unset")
	void configProperty_withoutInitialValue_staysUnset() throws Exception {
		QvtoExecutionContext ctx = QvtoExecutionContext.of(List.of(emptyExtent()), Map.of());
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property wanted : String;
				    main() { log('undefined=' + wanted.oclIsUndefined().toString()); }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "undefined=true");
	}

	// ==== #443: a configuration property left without any value is reported ====

	@Test
	@DisplayName("a configuration property with no value and no initial value is reported (#443)")
	void configProperty_withNoValueAtAll_isReported() throws Exception {
		// the run is still a success: the property is undefined, which a transformation may well
		// handle, but nothing said so before — an empty output and an empty diagnostics list
		QvtoExecutionContext ctx = QvtoExecutionContext.of(List.of(emptyExtent()), Map.of());
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property wanted : String;
				    main() { log('ran'); }
				}
				""", ctx);
		assertSuccess(result);
		assertWarned(result, "configuration property 'wanted' has no value");
	}

	@Test
	@DisplayName("a configuration property with an initial value is not reported")
	void configProperty_withInitialValue_isNotReported() throws Exception {
		QvtoExecutionContext ctx = QvtoExecutionContext.of(List.of(emptyExtent()), Map.of());
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property wanted : String = 'A';
				    main() { log('ran'); }
				}
				""", ctx);
		assertSuccess(result);
		assertNotWarned(result, "has no value");
	}

	@Test
	@DisplayName("a configuration property whose value is supplied is not reported")
	void configProperty_supplied_isNotReported() throws Exception {
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(emptyExtent()), Map.of("wanted", "B"));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property wanted : String;
				    main() { log('ran'); }
				}
				""", ctx);
		assertSuccess(result);
		assertNotWarned(result, "has no value");
	}

	@Test
	@DisplayName("each property without a value is reported once, however often it is read")
	void configProperty_withNoValueAtAll_isReportedOncePerProperty() throws Exception {
		QvtoExecutionContext ctx = QvtoExecutionContext.of(List.of(emptyExtent()), Map.of());
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property first : String;
				    configuration property second : String;
				    main() {
				        log('a=' + first.oclIsUndefined().toString());
				        log('b=' + first.oclIsUndefined().toString());
				        log('c=' + second.oclIsUndefined().toString());
				    }
				}
				""", ctx);
		assertSuccess(result);
		assertEquals(1, warningsMatching(result, "configuration property 'first' has no value"));
		assertEquals(1, warningsMatching(result, "configuration property 'second' has no value"));
	}

	// ==== #503: the declared type of a configuration property ====

	@Test
	@DisplayName("a configuration property keeps the primitive type it declares (#503)")
	void configProperty_keepsItsDeclaredPrimitiveType() throws Exception {
		// the type was resolved and then overwritten with EString, whatever the script said
		OperationalTransformation t = parse("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property text : String;
				    configuration property limit : Integer;
				    configuration property ratio : Real;
				    configuration property verbose : Boolean;
				    main() { log('ran'); }
				}
				""");
		assertEquals(EcorePackage.Literals.ESTRING, typeOf(t, "text"));
		assertEquals(EcorePackage.Literals.EINT, typeOf(t, "limit"));
		assertEquals(EcorePackage.Literals.EDOUBLE, typeOf(t, "ratio"));
		assertEquals(EcorePackage.Literals.EBOOLEAN, typeOf(t, "verbose"));
	}

	@Test
	@DisplayName("a configuration property of a metamodel data type keeps it")
	void configProperty_ofAMetamodelDataType_keepsIt() throws Exception {
		OperationalTransformation t = parse("""
				modeltype TGT uses 'http://test/target/1.0';
				modeltype ECORE uses 'http://www.eclipse.org/emf/2002/Ecore';
				transformation test(out t : TGT) {
				    configuration property stamp : ecore::EDate;
				    main() { log('ran'); }
				}
				""");
		assertEquals(EcorePackage.Literals.EDATE, typeOf(t, "stamp"));
	}

	@Test
	@DisplayName("a configuration property of an enumeration keeps it")
	void configProperty_ofAnEnumeration_keepsIt() throws Exception {
		// an EEnum is an EDataType, so a value for it can be named in a configuration
		OperationalTransformation t = parse("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property level : TGT::Severity;
				    main() { log('ran'); }
				}
				""");
		assertEquals("Severity", typeOf(t, "level").getName());
	}

	@Test
	@DisplayName("a configuration property of a metamodel class is refused at parse")
	void configProperty_ofAMetamodelClass_isRefused() {
		// Eclipse QVTo refuses the same set: QvtOperationalUtil#isCreateFromStringSupported is
		// "a primitive type or an EDataType", and a class is neither
		QvtoParseException rejected = assertThrows(QvtoParseException.class, () -> parse("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property element : TGT::TargetElement;
				    main() { log('ran'); }
				}
				"""));
		assertTrue(rejected.getMessage().contains("configuration property 'element'"), rejected.getMessage());
		assertTrue(rejected.getMessage().contains("TargetElement"), rejected.getMessage());
	}

	@Test
	@DisplayName("a configuration property of a collection type is refused at parse")
	void configProperty_ofACollectionType_isRefused() {
		QvtoParseException rejected = assertThrows(QvtoParseException.class, () -> parse("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property names : Sequence(String);
				    main() { log('ran'); }
				}
				"""));
		assertTrue(rejected.getMessage().contains("configuration property 'names'"), rejected.getMessage());
	}

	// ==== #503: a supplied value that does not fit the declared type ====

	@Test
	@DisplayName("a supplied value of the wrong Java type is reported (#503)")
	void configProperty_suppliedValueOfTheWrongType_isReported() throws Exception {
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(emptyExtent()), Map.of("limit", "three"));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property limit : Integer;
				    main() { log('ran'); }
				}
				""", ctx);
		assertFalse(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage()
				.contains("configuration property 'limit'") && d.getMessage().contains("java.lang.String")),
				() -> "diagnostics: " + result.diagnostics());
	}

	@Test
	@DisplayName("a supplied value of the declared type is accepted")
	void configProperty_suppliedValueOfTheDeclaredType_isAccepted() throws Exception {
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(emptyExtent()), Map.of("limit", 3));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property limit : Integer;
				    main() { log('limit=' + limit.toString()); }
				}
				""", ctx);
		assertSuccess(result);
		assertLogged(result, "limit=3");
	}

	@Test
	@DisplayName("an Integer supplied for a Real is accepted: Integer conforms to Real (§8.3.1)")
	void configProperty_integerSuppliedForAReal_isAccepted() throws Exception {
		QvtoExecutionContext ctx = QvtoExecutionContext.of(
				List.of(emptyExtent()), Map.of("ratio", 3));
		QvtoExecutionResult result = execute("""
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(out t : TGT) {
				    configuration property ratio : Real;
				    main() { log('ratio=' + ratio.toString()); }
				}
				""", ctx);
		assertSuccess(result);
	}

	// ---- Helpers ----

	private static void assertSuccess(QvtoExecutionResult result) {
		assertNotNull(result);
		assertTrue(result.isSuccess(), () -> "Diagnostics: " + result.diagnostics());
	}

	private static EClassifier typeOf(OperationalTransformation t, String propertyName) {
		return t.getConfigProperty().stream()
				.filter(p -> propertyName.equals(p.getName()))
				.findFirst().orElseThrow(() -> new AssertionError("no configuration property '"
						+ propertyName + "' in " + t.getConfigProperty()))
				.getEType();
	}

	private static void assertWarned(QvtoExecutionResult result, String expected) {
		assertEquals(1, warningsMatching(result, expected),
				() -> "Expected one warning containing '" + expected
						+ "' but diagnostics were: " + result.diagnostics());
	}

	private static void assertNotWarned(QvtoExecutionResult result, String unexpected) {
		assertEquals(0, warningsMatching(result, unexpected),
				() -> "Expected no warning containing '" + unexpected
						+ "' but diagnostics were: " + result.diagnostics());
	}

	private static long warningsMatching(QvtoExecutionResult result, String text) {
		return result.diagnostics().stream()
				.filter(d -> d.getSeverity() == Diagnostic.WARNING)
				.filter(d -> d.getMessage().contains(text))
				.count();
	}

	private static void assertLogged(QvtoExecutionResult result, String expected) {
		boolean found = result.diagnostics().stream()
				.anyMatch(d -> d.getMessage().contains(expected));
		assertTrue(found, "Expected log containing '" + expected
				+ "' but diagnostics were: " + result.diagnostics());
	}
}
