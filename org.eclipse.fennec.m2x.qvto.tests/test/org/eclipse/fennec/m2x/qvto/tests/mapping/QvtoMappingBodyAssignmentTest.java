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
package org.eclipse.fennec.m2x.qvto.tests.mapping;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.fennec.m2x.qvto.api.BasicQvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.tests.AbstractQvtoEngineTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * §8.1.6, §8.2.1.15: a mapping's population section is an object expression on its result — the
 * long form of a body is {@code population { object result : T { … } }} — so an unqualified name
 * on the left of an assignment there is a property of {@code result}. A name that was also a
 * parameter, a variable or a model parameter in scope assigned to that instead, and the feature
 * stayed unset without a word (#497). A constructor body populates its result the same way.
 *
 * <p>The counterpart of #467, which settled the same question for an object expression body.
 */
class QvtoMappingBodyAssignmentTest extends AbstractQvtoEngineTest {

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
	@DisplayName("a mapping parameter named like a feature of the result does not take it")
	void aParameterNamedLikeTheFeature_doesNotTakeTheAssignment() throws Exception {
		QvtoExecutionResult result = run("""
				    mapping SourceElement::toT(name : String) : TargetElement { name := name; }
				    main() { log('r=' + s.objectsOfType(SourceElement)->first().map toT('k').name); }
				""");
		assertSuccess(result);
		assertLogged(result, "r=k");
	}

	@Test
	@DisplayName("the same in an explicit population section")
	void aParameterNamedLikeTheFeature_inAnExplicitPopulationSection() throws Exception {
		QvtoExecutionResult result = run("""
				    mapping SourceElement::toT(name : String) : TargetElement {
				        population { name := name; }
				    }
				    main() { log('r=' + s.objectsOfType(SourceElement)->first().map toT('k').name); }
				""");
		assertSuccess(result);
		assertLogged(result, "r=k");
	}

	@Test
	@DisplayName("the same in an end section, which populates the result too")
	void aParameterNamedLikeTheFeature_inAnEndSection() throws Exception {
		QvtoExecutionResult result = run("""
				    mapping SourceElement::toT(name : String) : TargetElement {
				        end { name := name; }
				    }
				    main() { log('r=' + s.objectsOfType(SourceElement)->first().map toT('k').name); }
				""");
		assertSuccess(result);
		assertLogged(result, "r=k");
	}

	@Test
	@DisplayName("a constructor body populates its result the same way")
	void aConstructorParameterNamedLikeTheFeature_doesNotTakeTheAssignment() throws Exception {
		QvtoExecutionResult result = run("""
				    constructor TargetElement::TargetElement(label : String) { label := label; }
				    main() { log('r=' + (new TargetElement('c')).label); }
				""");
		assertSuccess(result);
		assertLogged(result, "r=c");
	}

	@Test
	@DisplayName("a model parameter named like the feature is not written")
	void aModelParameterNamedLikeTheFeature_doesNotTakeTheAssignment() throws Exception {
		QvtoExecutionResult result = executeWithExtents("""
				modeltype SRC uses 'http://test/source/1.0';
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(in name : SRC, out t : TGT) {
				    mapping SourceElement::toT() : TargetElement { name := 'A'; }
				    main() {
				        var r := name.objectsOfType(SourceElement)->first().map toT();
				        log('r=' + r.name + ' model=' + name.rootObjects()->size().repr());
				    }
				}
				""", new BasicQvtoModelExtent(createSourceElement("a", 1)), emptyExtent());
		assertSuccess(result);
		assertLogged(result, "r=A model=1");
	}

	@Test
	@DisplayName("a module property named like the feature keeps its value")
	void aModulePropertyNamedLikeTheFeature_keepsItsValue() throws Exception {
		QvtoExecutionResult result = run("""
				    property name : String = 'module';
				    mapping SourceElement::toT() : TargetElement { name := 'A'; }
				    main() {
				        var r := s.objectsOfType(SourceElement)->first().map toT();
				        log('r=' + r.name + ' property=' + this.name);
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "r=A property=module");
	}

	@Test
	@DisplayName("the explicit result.name form is unchanged")
	void theExplicitResultForm_isUnchanged() throws Exception {
		QvtoExecutionResult result = run("""
				    mapping SourceElement::toT(name : String) : TargetElement { result.name := name; }
				    main() { log('r=' + s.objectsOfType(SourceElement)->first().map toT('k').name); }
				""");
		assertSuccess(result);
		assertLogged(result, "r=k");
	}

	@Test
	@DisplayName("a body with no name in common is unchanged")
	void aBodyWithoutAClash_isUnchanged() throws Exception {
		QvtoExecutionResult result = run("""
				    mapping SourceElement::toT() : TargetElement { name := self.name + '!'; }
				    main() { log('r=' + s.objectsOfType(SourceElement)->first().map toT().name); }
				""");
		assertSuccess(result);
		assertLogged(result, "r=a!");
	}

	@Test
	@DisplayName("a variable declared in the body itself keeps its name")
	void aLocalOfTheBody_keepsItsName() throws Exception {
		QvtoExecutionResult result = run("""
				    mapping SourceElement::toT() : TargetElement {
				        var name : String := 'local';
				        name := name + '!';
				        label := name;
				    }
				    main() {
				        var r := s.objectsOfType(SourceElement)->first().map toT();
				        log('r=' + r.label + ' feature=' + r.name.oclIsUndefined().repr());
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "r=local! feature=true");
	}

	@Test
	@DisplayName("the init section still writes the parameter: result does not exist there yet")
	void theInitSection_stillWritesTheParameter() throws Exception {
		QvtoExecutionResult result = run("""
				    mapping SourceElement::toT(label : String) : TargetElement {
				        init { label := label + '-init'; }
				        name := label;
				    }
				    main() {
				        var r := s.objectsOfType(SourceElement)->first().map toT('k');
				        log('r=' + r.name + ' feature=' + r.label.oclIsUndefined().repr());
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "r=k-init feature=true");
	}

	@Test
	@DisplayName("a helper still assigns its own parameter, not a feature of self")
	void aHelper_stillAssignsItsOwnParameter() throws Exception {
		QvtoExecutionResult result = run("""
				    helper SourceElement::touch(name : String) : String {
				        name := 'written';
				        return name + '/' + self.name;
				    }
				    main() { log('r=' + s.objectsOfType(SourceElement)->first().touch('k')); }
				""");
		assertSuccess(result);
		assertLogged(result, "r=written/a");
	}

	@Test
	@DisplayName("a mapping with several results binds result to a tuple, which has no feature")
	void aMappingWithSeveralResults_isUnchanged() throws Exception {
		QvtoExecutionResult result = run("""
				    mapping SourceElement::toT(name : String) : a : TargetElement, b : TargetElement {
				        a.name := name;
				        b.name := name + '2';
				    }
				    main() {
				        var r := s.objectsOfType(SourceElement)->first().map toT('k');
				        log('r=' + r.a.name + ',' + r.b.name);
				    }
				""");
		assertSuccess(result);
		assertLogged(result, "r=k,k2");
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
