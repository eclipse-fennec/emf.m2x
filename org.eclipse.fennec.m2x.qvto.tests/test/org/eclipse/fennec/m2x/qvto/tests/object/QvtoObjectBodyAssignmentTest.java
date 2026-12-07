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
package org.eclipse.fennec.m2x.qvto.tests.object;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.fennec.m2x.qvto.api.BasicQvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionContext;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.tests.AbstractQvtoEngineTest;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * §8.2.1.24: the body of an object expression populates the object, so an unqualified name on the
 * left of an assignment is a property of that object. A name that is also a variable, a parameter
 * or a model parameter in scope assigned to that instead, and the feature stayed unset without a
 * word (#467).
 *
 * <p>The right-hand side is unchanged: there the name is read, and a variable in scope is what it
 * reads, which is what makes {@code name := name} the natural way to fill a feature from a
 * parameter of the same name.
 */
class QvtoObjectBodyAssignmentTest extends AbstractQvtoEngineTest {

	@BeforeAll
	static void registerEcore() {
		EPackage.Registry.INSTANCE.put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
	}

	private static QvtoExecutionResult run(String body) throws Exception {
		return executeWithExtents("""
				modeltype SRC uses 'http://test/source/1.0';
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(in s : SRC, out t : TGT) {
				%s
				}
				""".formatted(body), new BasicQvtoModelExtent(createSourceElement("a", 1)), emptyExtent());
	}

	@Test
	@DisplayName("a helper parameter named like the feature: the feature is assigned, from it")
	void aParameterNamedLikeTheFeature_doesNotTakeTheAssignment() throws Exception {
		QvtoExecutionResult result = run("""
				    helper make(name : String) : TargetElement {
				        return object TargetElement@t { name := name; };
				    }
				    main() { log('name=' + make('k').name); }
				""");
		assertSuccess(result);
		assertLogged(result, "name=k");
	}

	@Test
	@DisplayName("the issue's shape: one feature from the parameter of its name, one from another")
	void twoFeatures_oneNamedLikeTheParameter_areBothAssigned() throws Exception {
		QvtoExecutionResult result = run("""
				    helper entry(label : String) : TargetElement {
				        return object TargetElement@t { label := label; name := label; };
				    }
				    main() {
				        var e := entry('k');
				        log('label=' + e.label + ' name=' + e.name);
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "label=k name=k");
	}

	@Test
	@DisplayName("a model parameter named like the feature: the feature is assigned, not the model")
	void aModelParameterNamedLikeTheFeature_doesNotTakeTheAssignment() throws Exception {
		QvtoExecutionResult result = executeWithExtents("""
				modeltype SRC uses 'http://test/source/1.0';
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(in name : SRC, out t : TGT) {
				    main() {
				        var e := object TargetElement@t { name := 'A'; };
				        log('name=' + e.name + ' model=' + name.rootObjects()->size().repr());
				    }
				}
				""", new BasicQvtoModelExtent(createSourceElement("a", 1)), emptyExtent());
		assertSuccess(result);
		assertLogged(result, "name=A model=1");
	}

	@Test
	@DisplayName("a local of the enclosing scope named like the feature keeps its value")
	void aLocalNamedLikeTheFeature_isNotWritten() throws Exception {
		QvtoExecutionResult result = run("""
				    main() {
				        var label := 'outer';
				        var e := object TargetElement@t { label := 'inner'; };
				        log('feature=' + e.label + ' local=' + label);
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "feature=inner local=outer");
	}

	@Test
	@DisplayName("an iterator variable named like the feature is not written either")
	void anIteratorNamedLikeTheFeature_isNotWritten() throws Exception {
		QvtoExecutionResult result = run("""
				    main() {
				        var made := s.objectsOfType(SourceElement)->collect(name |
				            object TargetElement@t { name := name.name + '!'; });
				        log('made=' + made->collect(x | x.name)->joinfields(',', '', ''));
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "made=a!");
	}

	@Test
	@DisplayName("+= to a many-valued feature named like a variable in scope")
	void anAddAssignToAFeatureNamedLikeAVariable_fillsTheFeature() throws Exception {
		QvtoExecutionResult result = run("""
				    main() {
				        var elements := Sequence{object TargetElement@t { name := 'x'; }};
				        var c := object TargetContainer@t { elements += elements; };
				        log('held=' + c.elements->size().repr() + ' var=' + elements->size().repr());
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "held=1 var=1");
	}

	@Test
	@DisplayName("a named object expression resolves its own features the same way")
	void aNamedObjectExpression_assignsItsFeature() throws Exception {
		QvtoExecutionResult result = run("""
				    helper make(name : String) : TargetElement {
				        return object e : TargetElement@t { name := name; };
				    }
				    main() { log('name=' + make('k').name); }
				""");
		assertSuccess(result);
		assertLogged(result, "name=k");
	}

	@Test
	@DisplayName("a nested object body answers for its own object, not the outer one")
	void nestedBodies_eachAssignTheirOwnFeature() throws Exception {
		QvtoExecutionResult result = run("""
				    helper make(name : String) : TargetContainer {
				        return object TargetContainer@t {
				            name := 'c-' + name;
				            elements += object TargetElement@t { name := 'e-' + name; };
				        };
				    }
				    main() {
				        var c := make('k');
				        log('outer=' + c.name + ' inner=' + c.elements->first().name);
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "outer=c-k inner=e-k");
	}

	@Test
	@DisplayName("a name the object has no feature of is still the variable it names")
	void aNameThatIsNoFeature_staysAVariableAssignment() throws Exception {
		QvtoExecutionResult result = run("""
				    main() {
				        var note := 'before';
				        var e := object TargetElement@t { note := 'inside'; name := note; };
				        log('note=' + note + ' name=' + e.name);
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "note=inside name=inside");
	}

	@Test
	@DisplayName("a variable declared in the body itself is the one its name assigns")
	void aLocalOfTheBody_keepsItsName() throws Exception {
		QvtoExecutionResult result = run("""
				    main() {
				        var e := object TargetElement@t {
				            var label : String := 'local';
				            label := label + '!';
				            name := label;
				        };
				        log('name=' + e.name + ' feature=' + e.label.oclIsUndefined().repr());
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "name=local! feature=true");
	}

	@Test
	@DisplayName("populating through an explicit variable after the body is unchanged")
	void theExplicitFormIsUnchanged() throws Exception {
		QvtoExecutionResult result = run("""
				    helper make(name : String) : TargetElement {
				        var e := object TargetElement@t {};
				        e.name := name;
				        return e;
				    }
				    main() { log('name=' + make('k').name); }
				""");
		assertSuccess(result);
		assertLogged(result, "name=k");
	}

	@Test
	@DisplayName("the issue's own reproduction, over Ecore")
	void theIssuesReproduction_fillsTheFeatures() throws Exception {
		QvtoExecutionResult result = execute("""
				modeltype E uses ecore('%s');
				transformation T(in source : E, out t : E);

				helper entry(key : String) : ecore::EStringToStringMapEntry {
				    return object ecore::EStringToStringMapEntry@t { key := key; value := key; };
				}
				main() {
				    var a := object ecore::EAnnotation@t { source := 'A'; };
				    a.details += entry('k');
				    log('src=' + a.source + ' entry=' + a.details->first().key
				        + '=' + a.details->first().value);
				}
				""".formatted(EcorePackage.eNS_URI),
				QvtoExecutionContext.of(new BasicQvtoModelExtent(), emptyExtent()));
		assertSuccess(result);
		assertLogged(result, "src=A entry=k=k");
	}

	private static void assertSuccess(QvtoExecutionResult result) {
		assertNotNull(result);
		assertTrue(result.isSuccess(), () -> "Diagnostics: " + result.diagnostics());
	}

	private static void assertLogged(QvtoExecutionResult result, String expected) {
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains(expected)),
				() -> "Expected log containing '" + expected + "' but diagnostics were: " + result.diagnostics());
	}
}
