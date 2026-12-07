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
package org.eclipse.fennec.m2x.qvto.parser;

import java.util.List;
import java.util.regex.Pattern;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.misc.IntervalSet;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.fennec.m2x.ocl.api.ParseDiagnostics;

/**
 * ANTLR4 error listener that collects all parse errors as {@link Resource.Diagnostic} instances.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
class QvtoErrorListener extends BaseErrorListener {

	/**
	 * The shared collector: the list and the diagnostic format are the same for every language,
	 * and only this class has to stay here — it extends ANTLR's {@code BaseErrorListener}, which
	 * the API bundle cannot see.
	 */
	private final ParseDiagnostics errors = new ParseDiagnostics();

	/** A keyword literal of the grammar, quotes included, as the vocabulary spells it. */
	private static final Pattern WORD_LITERAL = Pattern.compile("'[A-Za-z_][A-Za-z0-9_]*'");

	@Override
	public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol,
			int line, int charPositionInLine, String msg, RecognitionException e) {
		errors.addError(msg + escapeHint(recognizer, offendingSymbol, e), line, charPositionInLine);
	}

	/**
	 * OCL §9.3: a word the grammar keeps for itself is written {@code _'word'} where a name is
	 * meant, and §7.4.11 says the same of the restricted words. Named only where a name was
	 * one of the alternatives, and conditionally: the word may be misplaced syntax (#453).
	 *
	 * @return the hint, or an empty string where no escape would have helped
	 */
	private static String escapeHint(Recognizer<?, ?> recognizer, Object offendingSymbol,
			RecognitionException e) {
		if (recognizer == null || e == null || !(offendingSymbol instanceof Token token)) {
			return "";
		}
		String literal = recognizer.getVocabulary().getLiteralName(token.getType());
		if (literal == null || !WORD_LITERAL.matcher(literal).matches()) {
			return "";
		}
		IntervalSet expected = e.getExpectedTokens();
		if (expected == null || !expected.contains(QvtOParser.IDENTIFIER)) {
			return "";
		}
		String word = literal.substring(1, literal.length() - 1);
		return " (if '%s' is meant as a name, write _'%s' — §9.3)".formatted(word, word);
	}

	/**
	 * Returns the collected errors.
	 *
	 * @return unmodifiable list of parse errors
	 */
	List<Resource.Diagnostic> getErrors() {
		return errors.getDiagnostics();
	}

	/**
	 * Returns whether any errors were collected.
	 *
	 * @return {@code true} if errors were collected
	 */
	boolean hasErrors() {
		return errors.hasErrors();
	}
}
