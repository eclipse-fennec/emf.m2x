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
package org.eclipse.fennec.m2x.ocl.engine.internal;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.EParameter;
import org.eclipse.fennec.m2x.model.ocl.OclExpression;

/**
 * Internal data structures for the Complete OCL {@code def:} expression registry.
 */
public final class DefRegistry {

	private DefRegistry() {}

	/**
	 * Key for the def-property/operation registry: (classifier, featureName).
	 */
	public record DefKey(EClassifier classifier, String featureName) {}

	/**
	 * Key for the document-body registry: (classifier, operation name, parameter types). The
	 * parameter types tell the overloads of one name and arity apart (OCL v2.4 §12.10, #460).
	 */
	public record BodyKey(EClassifier classifier, String operationName,
			List<EClassifier> parameterTypes) {

		public BodyKey {
			parameterTypes = List.copyOf(parameterTypes);
		}

		/** The key of a {@code body:} for this operation of that classifier. */
		public static BodyKey of(EClassifier classifier, EOperation operation) {
			List<EClassifier> parameterTypes = new ArrayList<>();
			for (EParameter parameter : operation.getEParameters()) {
				parameterTypes.add(parameter.getEType());
			}
			return new BodyKey(classifier, operation.getName(), parameterTypes);
		}

		/** The same operation on another classifier, for the walk up the supertypes. */
		public BodyKey on(EClassifier other) {
			return new BodyKey(other, operationName, parameterTypes);
		}
	}

	/**
	 * Entry in the def-property registry. Holds the body expression, optional
	 * parameter names (for def-operations), and static flag.
	 */
	public record DefEntry(OclExpression body, List<String> parameterNames, boolean isStatic) {
		public DefEntry {
			parameterNames = List.copyOf(parameterNames);
		}

		public boolean isOperation() {
			return !parameterNames.isEmpty();
		}
	}
}
