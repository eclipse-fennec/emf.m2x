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
import java.util.Map;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.eclipse.fennec.m2x.qvto.api.BasicQvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoConfiguration;
import org.eclipse.fennec.m2x.qvto.api.QvtoEngine;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionContext;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.engine.QvtoEngines;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * An enumeration compared with a String keeps nothing and reports nothing: the filter is a
 * constant, and the run succeeds (#452). The comparison is legal QVT-O, so the parse warns
 * rather than rejecting the unit, and the warning reaches the run.
 */
class QvtoDisjointComparisonTest {

	private static final String NS_URI = "http://example.org/m2x/qvto/notes";

	private static final String WARNING = "'=' compares notes::Shade with String; the two types "
			+ "share no value, the result is always false. Did you mean Shade::RED?";

	@Test
	@DisplayName("#452: a shade compared with a String warns, at the comparison")
	void aShadeComparedWithAString() throws Exception {
		QvtoEngine engine = engine();
		OperationalTransformation t = engine.parse(transformation("n.shade = 'RED'"), "T");

		QvtoExecutionResult result = run(engine, t);

		assertTrue(result.isSuccess(), () -> "" + result.diagnostics());
		assertEquals(List.of("T:3:55: " + WARNING), result.diagnostics().stream()
				.filter(d -> d.getSeverity() == Diagnostic.WARNING)
				.map(Diagnostic::getMessage).toList());
	}

	@Test
	@DisplayName("#452: the comparison the author meant keeps the red notes and warns about nothing")
	void aShadeComparedWithItsLiteral() throws Exception {
		QvtoEngine engine = engine();
		OperationalTransformation t = engine.parse(transformation("n.shade = Shade::RED"), "T");

		QvtoExecutionResult result = run(engine, t);

		assertTrue(result.isSuccess(), () -> "" + result.diagnostics());
		assertEquals(List.of(), result.diagnostics().stream().map(Object::toString).toList());
	}

	// ==================== Helpers ====================

	private static String transformation(String condition) {
		return """
				modeltype NOTES uses '%s';
				transformation T(in src : NOTES, out dst : NOTES);
				main() { src.rootObjects()[Note]->select(n | %s)->map copy(); }
				mapping Note::copy() : Note { result.body := self.body; }
				""".formatted(NS_URI, condition);
	}

	/** Runs the transformation over three notes — RED, BLUE, RED — and returns what it reported. */
	private static QvtoExecutionResult run(QvtoEngine engine, OperationalTransformation t) {
		EPackage notes = notes();
		EClass note = (EClass) notes.getEClassifier("Note");
		EEnum shade = (EEnum) notes.getEClassifier("Shade");
		BasicQvtoModelExtent src = new BasicQvtoModelExtent();
		for (String colour : List.of("RED", "BLUE", "RED")) {
			EObject instance = EcoreUtil.create(note);
			instance.eSet(note.getEStructuralFeature("shade"), shade.getEEnumLiteral(colour));
			instance.eSet(note.getEStructuralFeature("body"), colour.toLowerCase());
			src.getContents().add(instance);
		}
		return engine.execute(t, QvtoExecutionContext.of(
				List.of(src, new BasicQvtoModelExtent()), Map.of()));
	}

	private static QvtoEngine engine() {
		return QvtoEngines.create(QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.registerPackage(notes()).build());
	}

	/** {@code enum Shade { RED, BLUE }} and {@code class Note { body : String; shade : Shade }}. */
	private static EPackage notes() {
		EPackage notes = EcoreFactory.eINSTANCE.createEPackage();
		notes.setName("notes");
		notes.setNsPrefix("notes");
		notes.setNsURI(NS_URI);
		EEnum shade = EcoreFactory.eINSTANCE.createEEnum();
		shade.setName("Shade");
		int value = 0;
		for (String colour : List.of("RED", "BLUE")) {
			EEnumLiteral literal = EcoreFactory.eINSTANCE.createEEnumLiteral();
			literal.setName(colour);
			literal.setValue(value++);
			shade.getELiterals().add(literal);
		}
		EClass note = EcoreFactory.eINSTANCE.createEClass();
		note.setName("Note");
		EAttribute body = EcoreFactory.eINSTANCE.createEAttribute();
		body.setName("body");
		body.setEType(EcorePackage.Literals.ESTRING);
		note.getEStructuralFeatures().add(body);
		EAttribute colour = EcoreFactory.eINSTANCE.createEAttribute();
		colour.setName("shade");
		colour.setEType(shade);
		note.getEStructuralFeatures().add(colour);
		notes.getEClassifiers().add(shade);
		notes.getEClassifiers().add(note);
		return notes;
	}
}
