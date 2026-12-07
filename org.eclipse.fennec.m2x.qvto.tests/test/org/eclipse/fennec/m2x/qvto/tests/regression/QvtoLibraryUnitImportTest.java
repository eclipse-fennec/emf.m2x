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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import org.eclipse.fennec.m2x.qvto.parser.QvtoParserSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * §8.4.1: a file holds one compilation unit, and its import statements are that unit's, whether
 * the unit is a transformation or a library. A standalone library parses into a synthetic
 * transformation wrapper, and the file's imports stayed on the wrapper — which the linker drops
 * when it unwraps the library, so they were never resolved and never reported (#493).
 */
class QvtoLibraryUnitImportTest {

	private static final String LIB = """
			library Lib {
			    helper shout(s : String) : String { return s.toUpper() + '!' }
			}
			""";

	private static final String MAIN = """
			import Outer;
			transformation Main() access Outer {
			    main() { log('m'); }
			}
			""";

	@Test
	@DisplayName("an unresolvable import of a library unit is reported")
	void anUnresolvableImportInALibrary_isReported() throws Exception {
		List<String> errors = linkErrorsOf(MAIN, Map.of("Outer", """
				import deep.Missing;
				library Outer { helper use() : String { return 'u' } }
				"""));

		assertEquals(1, errors.size(), String.valueOf(errors));
		assertTrue(errors.get(0).contains("Cannot resolve import: deep.Missing"), errors.get(0));
	}

	@Test
	@DisplayName("a cycle between two library files is reported")
	void aCycleBetweenTwoLibraries_isReported() throws Exception {
		List<String> errors = linkErrorsOf("""
				import A;
				transformation Main() access A { main() { log('m'); } }
				""", Map.of(
						"A", "import B;\nlibrary A { helper a() : String { return 'a' } }\n",
						"B", "import A;\nlibrary B { helper b() : String { return 'b' } }\n"));

		assertEquals(1, errors.size(), String.valueOf(errors));
		assertTrue(errors.get(0).contains("Circular import detected: A"), errors.get(0));
	}

	@Test
	@DisplayName("the library a resolver yields carries the imports of its file, resolved")
	void theResolvedLibrary_carriesItsImports() throws Exception {
		QvtoEngine engine = engineWith(Map.of("Lib", LIB, "Outer", """
				import Lib;
				library Outer { helper use() : String { return 'u' } }
				"""));
		OperationalTransformation main = engine.parse(MAIN, "Main");

		QvtoExecutionResult result = engine.execute(main, QvtoExecutionContext.of());

		assertEquals(List.of(), linkErrorsIn(result), "the unit has to link");
		Module outer = main.getModuleImport().stream()
				.map(ModuleImport::getImportedModule)
				.filter(imported -> imported != null && "Outer".equals(imported.getName()))
				.findFirst().orElse(null);
		assertNotNull(outer, "Outer is bound");
		List<Module> imports = outer.getModuleImport().stream()
				.map(ModuleImport::getImportedModule).filter(java.util.Objects::nonNull).toList();
		assertEquals(List.of("Lib"), imports.stream().map(Module::getName).toList());
		assertNull(imports.get(0).getEAnnotation(QvtoParserSupport.LINKER_STUB_ANNOTATION),
				"and it is resolved, not a stub");
	}

	// ==================== Helpers ====================

	private static List<String> linkErrorsOf(String source, Map<String, String> units) throws Exception {
		QvtoEngine engine = engineWith(units);
		OperationalTransformation main = engine.parse(source, "Main");
		return linkErrorsIn(engine.execute(main, QvtoExecutionContext.of()));
	}

	private static List<String> linkErrorsIn(QvtoExecutionResult result) {
		return result.diagnostics().stream().map(Diagnostic::getMessage)
				.filter(message -> message != null && message.startsWith("Link error")).toList();
	}

	private static QvtoEngine engineWith(Map<String, String> units) {
		QvtoUnitResolver resolver = name -> Optional.ofNullable(units.get(name))
				.map(source -> new QvtoUnit.SourceUnit(name, URI.createURI("inline:" + name), source));
		return QvtoEngines.create(QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.addUnitResolver(resolver).unitResolverEnabled(true).build());
	}
}
