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
import org.eclipse.fennec.m2x.model.ocl.Constraint;

/**
 * The constraints of a Complete OCL document and what the parse noticed without rejecting the
 * document for it (#440) — the document's answer to {@link OclParsedExpression}.
 *
 * @param constraints the constraints the document declares, in the order it declares them
 * @param warnings what the parse noticed, each positioned in the text, possibly empty
 * @since 1.1
 */
public record OclParsedDocument(List<Constraint> constraints, List<Resource.Diagnostic> warnings) {

	/**
	 * Validates the arguments and takes a copy of both lists.
	 */
	public OclParsedDocument {
		constraints = List.copyOf(Objects.requireNonNull(constraints, "constraints must not be null"));
		warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings must not be null"));
	}
}
