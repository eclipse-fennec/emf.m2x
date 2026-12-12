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
package org.eclipse.fennec.m2x.ocl.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.fennec.m2x.ocl.api.OclEngine;
import org.eclipse.fennec.m2x.ocl.api.OclExpressionCache;
import org.eclipse.fennec.m2x.ocl.api.OclParseException;
import org.eclipse.fennec.m2x.ocl.api.OclParsedDocument;
import org.eclipse.fennec.m2x.ocl.api.OclParsedExpression;
import org.eclipse.fennec.m2x.ocl.engine.OclEngines;
import org.eclipse.fennec.m2x.ocl.engine.OclLruExpressionCache;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What the parse noticed and did not reject the unit for (#440). {@code parse} answers with the
 * expression alone and throws where the text is wrong; {@code parseWithDiagnostics} answers with
 * both, as {@code evaluateWithDiagnostics} does for a run.
 */
class OclParseWarningsTest extends AbstractOclTest {

	private static final String DISJOINT =
			"'=' compares company::Status with String; the two types share no value, "
					+ "the result is always false. Did you mean Status::SENIOR?";

	private static List<String> messages(List<Resource.Diagnostic> warnings) {
		return warnings.stream().map(Resource.Diagnostic::getMessage).toList();
	}

	private static List<String> positions(List<Resource.Diagnostic> warnings) {
		return warnings.stream().map(w -> w.getLine() + ":" + w.getColumn()).toList();
	}

	@Test
	@DisplayName("#440: an expression with nothing to say about it warns about nothing")
	void anExpressionWithoutWarnings() throws OclParseException {
		OclParsedExpression parsed = engine.parseWithDiagnostics("self.name", personClass);

		assertNotNull(parsed.expression());
		assertEquals(List.of(), parsed.warnings());
	}

	@Test
	@DisplayName("#440: a warning of the parse arrives with the expression")
	void aWarningOfTheParse() throws OclParseException {
		OclParsedExpression parsed = engine.parseWithDiagnostics("self.status = 'SENIOR'", personClass);

		assertNotNull(parsed.expression());
		assertEquals(List.of(DISJOINT), messages(parsed.warnings()));
		assertEquals(List.of("1:14"), positions(parsed.warnings()), "at the argument it compares");
	}

	@Test
	@DisplayName("#440: the variables of the expression are declared to this parse as well")
	void aWarningWithVariablesInScope() throws OclParseException {
		OclParsedExpression parsed = engine.parseWithDiagnostics("x = 'SENIOR'", personClass,
				Map.of("x", personClass.getEStructuralFeature("status").getEType()));

		assertEquals(List.of("'=' compares company::Status with String; the two types share no "
				+ "value, the result is always false. Did you mean Status::SENIOR?"),
				messages(parsed.warnings()));
	}

	@Test
	@DisplayName("#440: a document's warnings come with its constraints")
	void theWarningsOfADocument() throws OclParseException {
		OclParsedDocument parsed = engine.parseDocumentWithDiagnostics("""
				context company::Person
				  inv isSenior: self.status = 'SENIOR'
				""");

		assertEquals(1, parsed.constraints().size(), () -> "" + parsed.constraints());
		assertEquals(List.of(DISJOINT), messages(parsed.warnings()));
		assertEquals(List.of("2:30"), positions(parsed.warnings()),
				"positioned in the document, not in the expression");
	}

	@Test
	@DisplayName("#440: an expression the cache answers keeps its warnings")
	void aCachedExpressionKeepsItsWarnings() throws OclParseException {
		OclExpressionCache cache = OclLruExpressionCache.ofSize(16);
		OclEngine cached = OclEngines.create(new OclParserSupport(), cache);

		assertEquals(List.of(DISJOINT),
				messages(cached.parseWithDiagnostics("self.status = 'SENIOR'", personClass).warnings()));
		assertEquals(List.of(DISJOINT),
				messages(cached.parseWithDiagnostics("self.status = 'SENIOR'", personClass).warnings()),
				"the second parse is answered by the cache, and says the same");
	}

	@Test
	@DisplayName("#440: text that does not parse is still a parse exception")
	void textThatDoesNotParse() {
		OclParseException rejected = assertThrows(OclParseException.class,
				() -> engine.parseWithDiagnostics("self.age +", personClass));

		assertTrue(rejected.getMessage() != null && !rejected.getMessage().isBlank(), rejected::getMessage);
	}

	@Test
	@DisplayName("#440: parse answers the same expression, warnings and all")
	void parseAnswersTheSameExpression() throws OclParseException {
		assertNotNull(engine.parse("self.status = 'SENIOR'", personClass),
				"a warning is no reason to reject the expression");
	}
}
