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
package org.eclipse.fennec.m2x.ocl.api;

import java.util.List;
import java.util.Objects;

import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.fennec.m2x.model.ocl.OclExpression;

/**
 * A parsed expression and what the parse noticed without rejecting the text for it (#440).
 *
 * <p>Text the parser cannot make an expression of is a failure and arrives as an
 * {@link OclParseException}. A warning is the other case: the expression is there, it is what
 * the text says, and something about it is worth a word — a name spelled the way OCL 2.0 and
 * 2.2 escaped a keyword (§9.3), a comparison of two types that share no value (#452). The host
 * decides what to do with it; nothing here rejects the unit.
 *
 * @param expression the parsed AST, never {@code null}
 * @param warnings what the parse noticed, each positioned in the text, possibly empty
 * @since 1.1
 */
public record OclParsedExpression(OclExpression expression, List<Resource.Diagnostic> warnings) {

	/**
	 * Validates the arguments and takes a copy of the warnings.
	 */
	public OclParsedExpression {
		Objects.requireNonNull(expression, "expression must not be null");
		warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings must not be null"));
	}
}
