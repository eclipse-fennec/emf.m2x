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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.fennec.m2x.qvto.api.BasicQvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.tests.AbstractQvtoEngineTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The reflective operations Ecore declares on {@code EObject} — {@code eClass}, {@code eContainer},
 * {@code eContents}, {@code eIsSet} and their siblings — called from a transformation (#459).
 *
 * <p>They are the reflective style a transformation over an open metamodel is written in, and
 * {@code eIsSet} is the only way to tell an unset attribute from one holding its default.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
class QvtoE2eEObjectOperationsTest extends AbstractQvtoEngineTest {

	/** A transformation over the Ecore metamodel, whose objects are of a generated model. */
	private static final String ECORE_HEADER = """
			modeltype ECORE uses 'http://www.eclipse.org/emf/2002/Ecore';
			transformation test(in m : ECORE) {
			    main() {
			""";

	// ==== on an object of a generated model ====

	@Test
	@DisplayName("eClass() answers the object's class")
	void eClass_answersTheClass() throws Exception {
		assertLogs("""
				var a := object ecore::EAttribute { name := 'a'; };
				log('class=' + a.eClass().name);
				""", "class=EAttribute");
	}

	@Test
	@DisplayName("eContainer() answers the containing object")
	void eContainer_answersTheContainer() throws Exception {
		assertLogs("""
				var c := object ecore::EClass { name := 'C'; };
				var a := object ecore::EAttribute { name := 'a'; };
				c.eStructuralFeatures += a;
				log('container=' + a.eContainer().oclAsType(ecore::ENamedElement).name);
				""", "container=C");
	}

	@Test
	@DisplayName("eContainer() of an object with no container is null")
	void eContainer_withoutAContainer_isNull() throws Exception {
		assertLogs("""
				var c := object ecore::EClass { name := 'C'; };
				log('none=' + c.eContainer().oclIsUndefined().repr());
				""", "none=true");
	}

	@Test
	@DisplayName("eContainingFeature() answers the feature holding the object")
	void eContainingFeature_answersTheFeature() throws Exception {
		assertLogs("""
				var c := object ecore::EClass { name := 'C'; };
				var a := object ecore::EAttribute { name := 'a'; };
				c.eStructuralFeatures += a;
				log('feature=' + a.eContainingFeature().name);
				""", "feature=eStructuralFeatures");
	}

	@Test
	@DisplayName("eContents() and eAllContents() answer the contained objects")
	void eContents_answersTheContents() throws Exception {
		assertLogs("""
				var c := object ecore::EClass { name := 'C'; };
				c.eStructuralFeatures += object ecore::EAttribute { name := 'a'; };
				log('contents=' + c.eContents()->size().repr()
				    + '/' + c.eAllContents()->size().repr());
				""", "contents=1/1");
	}

	@Test
	@DisplayName("eIsProxy() answers false for an object that stands for itself")
	void eIsProxy_answersFalse() throws Exception {
		assertLogs("""
				var c := object ecore::EClass { name := 'C'; };
				log('proxy=' + c.eIsProxy().repr());
				""", "proxy=false");
	}

	@Test
	@DisplayName("eResource() of an object in no resource is null")
	void eResource_withoutAResource_isNull() throws Exception {
		assertLogs("""
				var c := object ecore::EClass { name := 'C'; };
				log('resource=' + c.eResource().oclIsUndefined().repr());
				""", "resource=true");
	}

	@Test
	@DisplayName("eIsSet() tells a set attribute from one holding its default")
	void eIsSet_tellsASetValueFromADefault() throws Exception {
		// the reason the issue was written: reading an unsettable attribute answers the default
		// either way, so eIsSet is what says whether the source stated a value
		assertLogs("""
				var c := object ecore::EClass { name := 'C'; };
				log('set=' + c.eIsSet(featureOf(c, 'name')).repr()
				    + '/' + c.eIsSet(featureOf(c, 'abstract')).repr());
				""", "set=true/false");
	}

	@Test
	@DisplayName("eGet(), eSet() and eUnset() read and write a feature by its declaration")
	void eGetSetUnset_readAndWriteAFeature() throws Exception {
		assertLogs("""
				var c := object ecore::EClass { name := 'C'; };
				var f := featureOf(c, 'name');
				c.eSet(f, 'renamed');
				log('get=' + c.eGet(f).oclAsType(String));
				c.eUnset(f);
				log('unset=' + c.eIsSet(f).repr());
				""", "get=renamed");
	}

	// ==== on an object of a dynamic model ====

	@Test
	@DisplayName("eClass() answers the class of a dynamic object")
	void eClass_ofADynamicObject_answersTheClass() throws Exception {
		assertLogsOverSource("""
				log('class=' + e.eClass().name);
				""", "class=SourceElement");
	}

	@Test
	@DisplayName("eIsSet() answers for a dynamic object")
	void eIsSet_ofADynamicObject_answers() throws Exception {
		assertLogsOverSource("""
				log('set=' + e.eIsSet(e.eClass().eAllStructuralFeatures
				    ->select(f | f.name = 'name')->first()).repr());
				""", "set=true");
	}

	@Test
	@DisplayName("the operations answer after oclAsType(ecore::EObject) as well")
	void theOperations_answerAfterACast() throws Exception {
		assertLogsOverSource("""
				log('cast=' + e.oclAsType(ecore::EObject).eClass().name);
				""", "cast=SourceElement");
	}

	// ==== what an operation does is reported, never thrown ====

	@Test
	@DisplayName("a feature of another class is reported, and nothing is thrown out of execute")
	void eGet_withAForeignFeature_isReportedNotThrown() throws Exception {
		// EMF answers an IllegalArgumentException; the run has a diagnostics channel for it
		QvtoExecutionResult result = executeWithExtents("""
				modeltype ECORE uses 'http://www.eclipse.org/emf/2002/Ecore';
				modeltype SRC uses 'http://test/source/1.0';
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(in s : SRC, out t : TGT) {
				    main() {
				        var e := s.rootObjects()->first();
				        var c := object ecore::EClass { name := 'C'; };
				        c.eStructuralFeatures += object ecore::EAttribute { name := 'foreign'; };
				        log('got=' + e.eGet(c.eAllStructuralFeatures->first()).repr());
				    }
				}
				""", new BasicQvtoModelExtent(createSourceElement("e1", 1)), emptyExtent());

		assertNotNull(result);
		assertFalse(result.isSuccess(), () -> "Diagnostics: " + result.diagnostics());
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains("eGet")),
				() -> "Diagnostics: " + result.diagnostics());
	}

	@Test
	@DisplayName("eInvoke(), which the engine does not serve, is reported and not thrown")
	void eInvoke_isReportedNotThrown() throws Exception {
		// eInvoke is the mechanism the reflective operations stand in for, and is left to EMF:
		// a dynamic object answers it with an IllegalArgumentException, which belongs in the
		// diagnostics rather than out of execute()
		QvtoExecutionResult result = executeWithExtents("""
				modeltype ECORE uses 'http://www.eclipse.org/emf/2002/Ecore';
				modeltype SRC uses 'http://test/source/1.0';
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(in s : SRC, out t : TGT) {
				    main() {
				        var e := s.rootObjects()->first();
				        log('invoked=' + e.oclAsType(ecore::EObject).eInvoke(null, null).repr());
				    }
				}
				""", new BasicQvtoModelExtent(createSourceElement("e1", 1)), emptyExtent());

		assertNotNull(result);
		assertFalse(result.isSuccess(), () -> "Diagnostics: " + result.diagnostics());
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains("eInvoke")),
				() -> "Diagnostics: " + result.diagnostics());
	}

	// ---- Helpers ----

	/** Runs the body over the Ecore metamodel and expects the message in the log. */
	private static void assertLogs(String body, String expected) throws Exception {
		QvtoExecutionResult result = execute("""
				modeltype ECORE uses 'http://www.eclipse.org/emf/2002/Ecore';
				transformation test() {
				    helper featureOf(o : ecore::EObject, name : String) : ecore::EStructuralFeature {
				        return o.eClass().eAllStructuralFeatures->select(f | f.name = name)->first();
				    }
				    main() {
				%s
				    }
				}
				""".formatted(body.indent(8).stripTrailing()));

		assertSuccess(result);
		assertLogged(result, expected);
	}

	/** Runs the body over a source element bound to {@code e}. */
	private static void assertLogsOverSource(String body, String expected) throws Exception {
		EObject src = createSourceElement("e1", 1);
		QvtoExecutionResult result = executeWithExtents("""
				modeltype ECORE uses 'http://www.eclipse.org/emf/2002/Ecore';
				modeltype SRC uses 'http://test/source/1.0';
				modeltype TGT uses 'http://test/target/1.0';
				transformation test(in s : SRC, out t : TGT) {
				    main() {
				        var e := s.rootObjects()->first();
				%s
				    }
				}
				""".formatted(body.indent(8).stripTrailing()),
				new BasicQvtoModelExtent(src), emptyExtent());

		assertSuccess(result);
		assertLogged(result, expected);
	}

	private static void assertSuccess(QvtoExecutionResult result) {
		assertNotNull(result);
		assertTrue(result.isSuccess(), () -> "Diagnostics: " + result.diagnostics());
	}

	private static void assertLogged(QvtoExecutionResult result, String expected) {
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains(expected)),
				() -> "Expected a log containing '" + expected + "' but diagnostics were: "
						+ result.diagnostics());
	}
}
