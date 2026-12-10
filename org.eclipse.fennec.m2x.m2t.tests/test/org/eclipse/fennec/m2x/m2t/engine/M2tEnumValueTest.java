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
package org.eclipse.fennec.m2x.m2t.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.impl.EPackageRegistryImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fennec.m2x.m2t.api.M2tConfiguration;
import org.eclipse.fennec.m2x.m2t.api.M2tContext;
import org.eclipse.fennec.m2x.m2t.api.M2tEngine;
import org.eclipse.fennec.m2x.m2t.api.M2tResult;
import org.eclipse.fennec.m2x.model.m2t.M2tFactory;
import org.eclipse.fennec.m2x.model.m2t.M2tPackage;
import org.eclipse.fennec.m2x.model.m2t.Module;
import org.eclipse.fennec.m2x.model.m2t.Template;
import org.eclipse.fennec.m2x.model.m2t.VisibilityKind;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The value of an enumeration is a literal of it, not an instance of its classifier (#433).
 *
 * <p>Where the model is loaded dynamically, the value an enum-typed attribute holds is the
 * {@code EEnumLiteral} itself — an {@code EObject}, whose {@code eClass()} is Ecore's
 * {@code EEnumLiteral} and not the enumeration the feature is typed with. The runtime type test
 * of a loop variable, a template argument and a {@code let} (§8.1.8, §8.1.10, #366) read that
 * {@code eClass()} and found no `Privilege` in it, so a {@code for} over an enum-typed attribute
 * iterated nothing and failed the generation. A generated model holds the Java constant of the
 * literal instead, which the tests below pin as well.
 */
class M2tEnumValueTest {

	private static final String NS_URI = "http://example.org/m2x/enum/1.0";

	private EPackage.Registry registry;
	private EClass accessClass;
	private EEnum privilege;
	private EEnum colour;

	@BeforeEach
	void setUp() {
		EPackage database = EcoreFactory.eINSTANCE.createEPackage();
		database.setName("database");
		database.setNsPrefix("database");
		database.setNsURI(NS_URI);

		privilege = enumeration("Privilege", "SELECT", "INSERT", "UPDATE", "DELETE");
		colour = enumeration("Colour", "RED", "BLUE");
		accessClass = EcoreFactory.eINSTANCE.createEClass();
		accessClass.setName("Access");
		EAttribute grant = EcoreFactory.eINSTANCE.createEAttribute();
		grant.setName("grant");
		grant.setEType(privilege);
		grant.setLowerBound(1);
		grant.setUpperBound(-1);
		accessClass.getEStructuralFeatures().add(grant);

		database.getEClassifiers().add(privilege);
		database.getEClassifiers().add(colour);
		database.getEClassifiers().add(accessClass);

		registry = new EPackageRegistryImpl();
		registry.put(NS_URI, database);
		registry.put(M2tPackage.eNS_URI, M2tPackage.eINSTANCE);
	}

	@Test
	@DisplayName("#433: a for block iterates the literals a dynamic model holds")
	void aForBlockOverADynamicEnumAttribute() throws Exception {
		M2tResult result = generate("""
				[module t(_'http://example.org/m2x/enum/1.0')/]
				[template public main(a : Access)]
				[file ('out.sql', false)]
				GRANT [for (g : Privilege | a.grant) separator (', ')][g/][/for] ON t
				[/file]
				[/template]
				""", access("SELECT", "INSERT"));

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertEquals("GRANT SELECT, INSERT ON t", result.generatedFiles().get("out.sql").strip());
	}

	@Test
	@DisplayName("#433: a literal of another enumeration is still skipped, with an ERROR")
	void aLiteralOfAnotherEnumerationDoesNotFit() throws Exception {
		M2tResult result = generate("""
				[module t(_'http://example.org/m2x/enum/1.0')/]
				[template public main(a : Access)]
				[file ('out.sql', false)]
				GRANT [for (c : Colour | a.grant)][c/][/for] ON t
				[/file]
				[/template]
				""", access("SELECT", "INSERT"));

		assertFalse(result.isSuccess(), "a Privilege is no Colour");
		assertEquals("GRANT  ON t", result.generatedFiles().get("out.sql").strip());
		assertTrue(errors(result).get(0).getMessage()
				.contains("skips the elements that are no Colour, among them a Privilege"),
				() -> "the message names the enumeration of the literal, not Ecore's EEnumLiteral: "
						+ errors(result));
	}

	@Test
	@DisplayName("#433: a literal is an argument of a template parameter typed with its enumeration")
	void aLiteralAsATemplateArgument() throws Exception {
		M2tResult result = generate("""
				[module t(_'http://example.org/m2x/enum/1.0')/]
				[template public grant(g : Privilege)]GRANT [g/];[/template]
				[template public main(a : Access)]
				[file ('out.sql', false)]
				[for (g : Privilege | a.grant)][grant(g)/][/for]
				[/file]
				[/template]
				""", access("SELECT", "INSERT"));

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertEquals("GRANT SELECT;GRANT INSERT;", result.generatedFiles().get("out.sql").strip());
	}

	@Test
	@DisplayName("#433: a let typed with the enumeration keeps the literal")
	void aLiteralInALetOfItsType() throws Exception {
		M2tResult result = generate("""
				[module t(_'http://example.org/m2x/enum/1.0')/]
				[template public main(a : Access)]
				[file ('out.sql', false)]
				[let first : Privilege = a.grant->first()]GRANT [first/][/let]
				[/file]
				[/template]
				""", access("SELECT", "INSERT"));

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertEquals("GRANT SELECT", result.generatedFiles().get("out.sql").strip());
	}

	@Test
	@DisplayName("#433: the Java constant a generated model holds fits its enumeration too")
	void aGeneratedEnumConstant() throws Exception {
		Template template = M2tFactory.eINSTANCE.createTemplate();
		template.setName("greet");
		template.setVisibility(VisibilityKind.PROTECTED);

		M2tResult result = generate("""
				[module t(_'http://www.eclipse.org/fennec/m2x/m2t/1.0')/]
				[template public main(t : Template)]
				[file ('out.txt', false)]
				[for (v : VisibilityKind | t.visibility)][t.name/] is [v/][/for]
				[/file]
				[/template]
				""", template);

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertEquals("greet is protected", result.generatedFiles().get("out.txt").strip());
	}

	// ==================== Helpers ====================

	private EEnum enumeration(String name, String... literals) {
		EEnum enumeration = EcoreFactory.eINSTANCE.createEEnum();
		enumeration.setName(name);
		for (int i = 0; i < literals.length; i++) {
			EEnumLiteral literal = EcoreFactory.eINSTANCE.createEEnumLiteral();
			literal.setName(literals[i]);
			literal.setValue(i);
			enumeration.getELiterals().add(literal);
		}
		return enumeration;
	}

	/** An {@code Access} of the dynamic model whose {@code grant} holds the named literals. */
	private EObject access(String... granted) {
		EObject access = EcoreUtil.create(accessClass);
		@SuppressWarnings("unchecked")
		List<Object> grants = (List<Object>) access.eGet(accessClass.getEStructuralFeature("grant"));
		for (String name : granted) {
			grants.add(privilege.getEEnumLiteral(name));
		}
		return access;
	}

	private M2tResult generate(String template, EObject context) throws Exception {
		OclConfiguration ocl = OclConfiguration.builder(new OclParserSupport(registry)).build();
		M2tEngine engine = M2tEngines.create(M2tConfiguration.builder(ocl)
				.packageRegistry(registry)
				.build());
		Module module = engine.parse(template, "t");
		engine.link(module);
		return engine.execute(module, M2tContext.of(context));
	}

	private static List<Diagnostic> errors(M2tResult result) {
		return result.diagnostics().stream()
				.filter(d -> d.getSeverity() >= Diagnostic.ERROR)
				.toList();
	}
}
