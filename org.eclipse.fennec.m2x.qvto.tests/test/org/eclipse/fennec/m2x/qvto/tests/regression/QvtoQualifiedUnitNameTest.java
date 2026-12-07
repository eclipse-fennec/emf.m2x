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

import java.util.ArrayList;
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
 * {@code QvtoUnitResolver#resolveUnit} takes "the dot-separated qualified name", and
 * {@code ResourceSetUnitResolver} splits it on '.' to address the unit. The import statement
 * handed that name on, {@code access} and {@code extends} a '::'-separated one, so one unit was
 * named two ways and the resolver knew only one of them (#494).
 */
class QvtoQualifiedUnitNameTest {

	private static final String LIB = """
			library Lib {
			    helper shout(s : String) : String { return s.toUpper() + '!' }
			}
			""";

	private static final String ACCESS_ONLY = """
			transformation Main() access p.Lib {
			    main() { log(shout('a')); }
			}
			""";

	private static final String IMPORT_AND_ACCESS = """
			import p.Lib;
			transformation Main() access p.Lib {
			    main() { log(shout('a')); }
			}
			""";

	@Test
	@DisplayName("access of a qualified name asks the resolvers for the dotted name")
	void qualifiedAccess_asksForTheDottedName() throws Exception {
		List<String> asked = new ArrayList<>();
		QvtoEngine engine = engineWith(Map.of("p.Lib", LIB), asked);

		assertEquals(List.of("log: A!"), logOf(engine, ACCESS_ONLY));
		assertEquals(List.of("p.Lib"), asked);
	}

	@Test
	@DisplayName("import p.Lib; beside access p.Lib is one import")
	void importBesideAccess_ofAQualifiedName_isOneImport() throws Exception {
		List<String> asked = new ArrayList<>();
		QvtoEngine engine = engineWith(Map.of("p.Lib", LIB), asked);
		OperationalTransformation main = engine.parse(IMPORT_AND_ACCESS, "Main");

		QvtoExecutionResult result = engine.execute(main, QvtoExecutionContext.of());

		assertEquals(List.of(), linkErrorsIn(result), "the unit has to link");
		assertEquals(List.of("p.Lib"), asked, "the unit is resolved once");
		List<Module> named = main.getModuleImport().stream()
				.map(ModuleImport::getImportedModule)
				.filter(imported -> imported != null && "Lib".equals(imported.getName()))
				.toList();
		assertEquals(2, named.size(), "the import and the access are two declarations");
		assertSame(named.get(0), named.get(1), "of one module");
	}

	@Test
	@DisplayName("the compile path asks for the dotted name too")
	void compile_asksForTheDottedName() throws Exception {
		List<String> asked = new ArrayList<>();
		QvtoEngine engine = engineWith(Map.of("p.Lib", LIB), asked);

		engine.compile(ACCESS_ONLY, "Main");

		assertEquals(List.of("p.Lib"), asked.stream().distinct().toList());
	}

	// ==================== Helpers ====================

	private static List<String> logOf(QvtoEngine engine, String source) throws Exception {
		OperationalTransformation main = engine.parse(source, "Main");
		QvtoExecutionResult result = engine.execute(main, QvtoExecutionContext.of());
		assertEquals(List.of(), linkErrorsIn(result), "the unit has to link");
		return result.diagnostics().stream().map(Diagnostic::getMessage)
				.filter(message -> message != null && message.startsWith("log: ")).toList();
	}

	private static List<String> linkErrorsIn(QvtoExecutionResult result) {
		return result.diagnostics().stream().map(Diagnostic::getMessage)
				.filter(message -> message != null && message.startsWith("Link error")).toList();
	}

	private static QvtoEngine engineWith(Map<String, String> units, List<String> asked) {
		QvtoUnitResolver resolver = name -> {
			asked.add(name);
			return Optional.ofNullable(units.get(name))
					.map(source -> new QvtoUnit.SourceUnit(name, URI.createURI("inline:" + name), source));
		};
		return QvtoEngines.create(QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.addUnitResolver(resolver).unitResolverEnabled(true).build());
	}
}
