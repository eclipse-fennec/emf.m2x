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
import java.util.Map;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.fennec.m2x.model.ocl.Constraint;
import org.eclipse.fennec.m2x.model.ocl.OclExpression;
import org.osgi.annotation.versioning.ProviderType;

/**
 * Abstraction for OCL parsing, decoupling the engine from a specific parser implementation.
 *
 * <p>The engine receives an {@code OclExpressionParser} via constructor injection. In OSGi,
 * the parser is injected as an {@code @Reference}; in plain Java, the caller instantiates the
 * concrete parser implementation (e.g., {@code OclParserSupport}) and passes it to the engine.
 *
 * <p>This interface is named {@code OclExpressionParser} (not {@code OclParser}) to avoid
 * a naming collision with the ANTLR-generated {@code OclParser} class in the parser bundle.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
@ProviderType
public interface OclExpressionParser {

	/**
	 * Parses an OCL expression string in the context of the given classifier.
	 *
	 * @param expression the OCL expression text
	 * @param contextType the {@code EClassifier} that defines the type of {@code self}
	 * @return the parsed expression AST with types resolved
	 * @throws OclParseException if the expression contains syntax or type errors
	 */
	OclExpression parse(String expression, EClassifier contextType) throws OclParseException;

	/**
	 * Parses an OCL expression with variables in scope that evaluation will bind — the
	 * parameters of an operation whose body this is, {@code result} in a postcondition (OCL v2.4
	 * §12.2.1). A declared name is a variable; undeclared, the parser may read it as a property
	 * of an implicit source.
	 *
	 * <p>The default ignores the declarations, for parsers that predate them.
	 *
	 * @param expression the OCL expression text
	 * @param contextType the {@code EClassifier} that defines the type of {@code self}
	 * @param variables name and type of each variable in scope; a {@code null} type is unknown
	 * @return the parsed expression AST with types resolved
	 * @throws OclParseException if the expression contains syntax or type errors
	 */
	default OclExpression parse(String expression, EClassifier contextType, Map<String, EClassifier> variables)
			throws OclParseException {
		return parse(expression, contextType);
	}

	/**
	 * Parses a Complete OCL document, producing a list of constraints.
	 *
	 * @param oclDocument the Complete OCL document text
	 * @return the list of parsed constraints with context references populated
	 * @throws OclParseException if the document contains syntax or type errors
	 */
	List<Constraint> parseDocument(String oclDocument) throws OclParseException;

	/**
	 * Parses a Complete OCL document using the given resource set for package resolution.
	 *
	 * @param oclDocument the Complete OCL document text
	 * @param resourceSet the resource set whose package registry is used for classifier resolution
	 * @return the list of parsed constraints with context references populated
	 * @throws OclParseException if the document contains syntax or type errors
	 */
	default List<Constraint> parseDocument(String oclDocument, ResourceSet resourceSet)
			throws OclParseException {
		return parseDocument(oclDocument);
	}

	/**
	 * Parses an expression and answers with what the parse noticed about it besides (#440):
	 * a name spelled the way OCL 2.0 and 2.2 escaped a keyword (§9.3), a comparison of two
	 * types that share no value (#452). Text that is wrong is still a parse exception; a
	 * warning never rejects the expression, and {@link #parse} answers the same one.
	 *
	 * <p>The default has nothing to say, for parsers that notice nothing.
	 *
	 * @param expression the OCL expression text
	 * @param contextType the {@code EClassifier} that defines the type of {@code self}
	 * @param variables name and type of each variable in scope; a {@code null} type is unknown
	 * @return the expression and the warnings of its parse
	 * @throws OclParseException if the expression contains syntax or type errors
	 * @since 1.1
	 */
	default OclParsedExpression parseWithDiagnostics(String expression, EClassifier contextType,
			Map<String, EClassifier> variables) throws OclParseException {
		return new OclParsedExpression(parse(expression, contextType, variables), List.of());
	}

	/**
	 * Parses a Complete OCL document and answers with what the parse noticed about it
	 * besides — {@link #parseWithDiagnostics} for a whole document (#440).
	 *
	 * <p>The default has nothing to say, for parsers that notice nothing.
	 *
	 * @param oclDocument the Complete OCL document text
	 * @param resourceSet the resource set whose package registry is used for classifier
	 *        resolution, or {@code null} for the registry this parser was created with
	 * @return the constraints and the warnings of the parse
	 * @throws OclParseException if the document contains syntax or type errors
	 * @since 1.1
	 */
	default OclParsedDocument parseDocumentWithDiagnostics(String oclDocument, ResourceSet resourceSet)
			throws OclParseException {
		return new OclParsedDocument(resourceSet == null ? parseDocument(oclDocument)
				: parseDocument(oclDocument, resourceSet), List.of());
	}

	/**
	 * Checks the types of a parsed expression (OCL v2.4 §8.3.7): what {@code parse} reports as
	 * type errors, for an expression that may not have come from it — built by hand, loaded from
	 * a stored unit.
	 *
	 * <p>The default has no type checker and says so.
	 *
	 * @param expression the expression
	 * @param contextType the {@code EClassifier} that defines the type of {@code self}
	 * @return one ERROR per type that is known and does not fit; empty if the expression is valid
	 * @throws UnsupportedOperationException if this parser has no type checker
	 */
	default List<Diagnostic> validate(OclExpression expression, EClassifier contextType) {
		throw new UnsupportedOperationException("This parser has no type checker");
	}
}
