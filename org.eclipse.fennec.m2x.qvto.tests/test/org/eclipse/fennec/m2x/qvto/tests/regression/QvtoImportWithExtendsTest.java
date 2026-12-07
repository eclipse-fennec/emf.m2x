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
package org.eclipse.fennec.m2x.qvto.tests.regression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
import org.eclipse.fennec.m2x.model.qvtoperational.Module;
import org.eclipse.fennec.m2x.model.qvtoperational.ModuleImport;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.eclipse.fennec.m2x.qvto.api.QvtoConfiguration;
import org.eclipse.fennec.m2x.qvto.api.QvtoEngine;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionContext;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.api.QvtoUnit;
import org.eclipse.fennec.m2x.qvto.api.QvtoUnitResolver;
import org.eclipse.fennec.m2x.qvto.engine.QvtoEngines;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * §8.4.1: the import statement is what makes a compilation unit visible, and for a file holding
 * one transformation or library it "is not always necessary" — so {@code extends} and
 * {@code access} name the unit as well, and writing {@code import X;} beside them is the regular
 * form. The linker read the second declaration of one name as a cycle (#478).
 */
class QvtoImportWithExtendsTest {

	private static final String LIB = """
			library Lib {
			    helper shout(s : String) : String { return s.toUpper() + '!' }
			}
			""";

	private static final String BASE = """
			transformation Base() {
			    main() {}
			    helper greet() : String { return 'hi' }
			}
			""";

	@Test
	@DisplayName("import X; beside access X links and runs")
	void importBesideAccess_runs() throws Exception {
		assertEquals(List.of("log: A!"), logOf("""
				import Lib;
				transformation Main() access Lib {
				    main() { log(shout('a')); }
				}
				""", Map.of("Lib", LIB)));
	}

	@Test
	@DisplayName("import X; beside extends X links and runs")
	void importBesideExtends_runs() throws Exception {
		assertEquals(List.of("log: A!"), logOf("""
				import Lib;
				transformation Main() extends Lib {
				    main() { log(shout('a')); }
				}
				""", Map.of("Lib", LIB)));
	}

	@Test
	@DisplayName("import X; beside extends X, where X is a transformation")
	void importBesideExtendsATransformation_runs() throws Exception {
		assertEquals(List.of("log: hi"), logOf("""
				import Base;
				transformation Main() extends Base {
				    main() { log(greet()); }
				}
				""", Map.of("Base", BASE)));
	}

	@Test
	@DisplayName("both declarations of one name end at the same module, resolved once")
	void bothDeclarations_shareOneModule() throws Exception {
		QvtoEngine engine = engineWith(Map.of("Lib", LIB));
		OperationalTransformation main = engine.parse("""
				import Lib;
				transformation Main() access Lib {
				    main() { log(shout('a')); }
				}
				""", "Main");

		engine.execute(main, QvtoExecutionContext.of());

		List<Module> named = main.getModuleImport().stream()
				.map(ModuleImport::getImportedModule)
				.filter(imported -> imported != null && "Lib".equals(imported.getName()))
				.toList();
		assertEquals(2, named.size(), "the import and the access are two declarations");
		assertSame(named.get(0), named.get(1), "of one module");
	}

	@Test
	@DisplayName("a unit no resolver knows is reported once, not once per declaration")
	void anUnresolvableName_isReportedOnce() throws Exception {
		assertEquals(List.of("Link error: Cannot resolve import: Missing"), linkErrorsOf("""
				import Missing;
				transformation Main() access Missing {
				    main() { log('m'); }
				}
				""", Map.of()));
	}

	@Test
	@DisplayName("a cycle between two units is still a cycle")
	void aCycleBetweenTwoUnits_isStillReported() throws Exception {
		List<String> errors = linkErrorsOf("""
				import A;
				transformation Main() access A { main() {} }
				""", Map.of(
						"A", "import B;\ntransformation A() access B { main() {} }\n",
						"B", "import A;\ntransformation B() access A { main() {} }\n"));

		assertEquals(1, errors.size(), String.valueOf(errors));
		assertTrue(errors.get(0).contains("Circular import detected: A"), errors.get(0));
	}

	@Test
	@DisplayName("a unit that imports itself is still a cycle")
	void aUnitImportingItself_isStillReported() throws Exception {
		List<String> errors = linkErrorsOf("""
				import A;
				transformation Main() access A { main() {} }
				""", Map.of("A", "import A;\ntransformation A() { main() {} }\n"));

		assertEquals(1, errors.size(), String.valueOf(errors));
		assertTrue(errors.get(0).contains("Circular import detected: A"), errors.get(0));
	}

	// ==================== Helpers ====================

	/** Parses, links and runs the source; returns what it logged, having had to link. */
	private static List<String> logOf(String source, Map<String, String> units) throws Exception {
		List<String> messages = runOf(source, units);
		assertEquals(List.of(), linkErrorsIn(messages), "the unit has to link");
		return messages.stream().filter(message -> message.startsWith("log: ")).toList();
	}

	/** Parses, links and runs the source; returns the link errors that linking reported. */
	private static List<String> linkErrorsOf(String source, Map<String, String> units) throws Exception {
		return linkErrorsIn(runOf(source, units));
	}

	private static List<String> runOf(String source, Map<String, String> units) throws Exception {
		QvtoEngine engine = engineWith(units);
		OperationalTransformation main = engine.parse(source, "Main");
		QvtoExecutionResult result = engine.execute(main, QvtoExecutionContext.of());
		return result.diagnostics().stream().map(Diagnostic::getMessage)
				.filter(message -> message != null).toList();
	}

	private static List<String> linkErrorsIn(List<String> messages) {
		return messages.stream().filter(message -> message.startsWith("Link error")).toList();
	}

	private static QvtoEngine engineWith(Map<String, String> units) {
		QvtoUnitResolver resolver = name -> Optional.ofNullable(units.get(name))
				.map(source -> new QvtoUnit.SourceUnit(name, URI.createURI("inline:" + name), source));
		return QvtoEngines.create(QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.addUnitResolver(resolver).unitResolverEnabled(true).build());
	}
}
