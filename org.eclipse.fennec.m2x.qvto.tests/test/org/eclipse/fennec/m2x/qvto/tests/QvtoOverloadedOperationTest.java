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
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.fennec.m2x.qvto.api.BasicQvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An operation the metamodel overloads is chosen by its name and the types of the arguments
 * (#460).
 *
 * <p>Ecore declares {@code EClass::getEStructuralFeature(EInt)} and
 * {@code EClass::getEStructuralFeature(EString)}, and a transformation over an open metamodel
 * asks for a feature by name.
 */
class QvtoOverloadedOperationTest extends AbstractQvtoEngineTest {

	/** An {@code EClass} of the model, with one attribute named {@code name}. */
	private static EClass gauge() {
		EClass gauge = EcoreFactory.eINSTANCE.createEClass();
		gauge.setName("Gauge");
		EAttribute name = EcoreFactory.eINSTANCE.createEAttribute();
		name.setName("name");
		name.setEType(EcorePackage.Literals.ESTRING);
		gauge.getEStructuralFeatures().add(name);
		return gauge;
	}

	@Test
	@DisplayName("#460: a query asking for a feature by name resolves the String overload")
	void featureByNameResolvesTheStringOverload() throws QvtoParseException {
		QvtoExecutionResult result = executeWithExtents("""
				modeltype E uses 'http://www.eclipse.org/emf/2002/Ecore';
				transformation T(inout m : E);
				query q(x : ecore::EClass) : String = x.getEStructuralFeature('name').name;
				main() {
				    log(q(m.rootObjects()![EClass]));
				}
				""", new BasicQvtoModelExtent(gauge()));

		assertTrue(result.isSuccess(), () -> "diagnostics: " + messages(result));
		assertEquals(List.of("name"), logs(result));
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
