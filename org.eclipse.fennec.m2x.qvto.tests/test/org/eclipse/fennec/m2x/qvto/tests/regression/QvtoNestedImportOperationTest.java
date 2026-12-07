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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.URI;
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
 * §8.2.1.4: with extension semantics "importing the module is identical to defining the imported
 * operations and types of the imported module in the importing module", so an operation of a unit
 * an imported unit extends is that unit's own and reaches the one importing it. The operation
 * index stopped at the first level of imports (#492).
 */
class QvtoNestedImportOperationTest {

	private static final String LIB = """
			library Lib {
			    helper shout(s : String) : String { return s.toUpper() + '!' }
			}
			""";

	private static final String MAIN = """
			import A;
			transformation Main() access A {
			    main() { log(use()); }
			}
			""";

	@Test
	@DisplayName("a helper of an imported unit calls an operation of a unit it extends")
	void nestedExtends_isCallable() throws Exception {
		assertEquals(List.of("log: B!"), logOf(MAIN, Map.of("Lib", LIB, "A", """
				import Lib;
				transformation A() extends Lib {
				    main() {}
				    helper use() : String { return shout('b') }
				}
				""")));
	}

	@Test
	@DisplayName("a helper of an imported unit calls an operation of a unit it accesses")
	void nestedAccess_isCallable() throws Exception {
		assertEquals(List.of("log: B!"), logOf(MAIN, Map.of("Lib", LIB, "A", """
				import Lib;
				library A access Lib {
				    helper use() : String { return shout('b') }
				}
				""")));
	}

	@Test
	@DisplayName("the qualified form reaches it too")
	void nestedQualifiedCall_isCallable() throws Exception {
		assertEquals(List.of("log: B!"), logOf(MAIN, Map.of("Lib", LIB, "A", """
				import Lib;
				transformation A() extends Lib {
				    main() {}
				    helper use() : String { return Lib::shout('b') }
				}
				""")));
	}

	@Test
	@DisplayName("through two levels of imports")
	void twoLevels_areCallable() throws Exception {
		assertEquals(List.of("log: B!"), logOf(MAIN, Map.of("Lib", LIB, "B", """
				import Lib;
				library B access Lib {
				    helper deep() : String { return shout('b') }
				}
				""", "A", """
				import B;
				library A access B {
				    helper use() : String { return deep() }
				}
				""")));
	}

	@Test
	@DisplayName("a unit reached twice is indexed once")
	void aDiamond_isWalkedOnce() throws Exception {
		assertEquals(List.of("log: A!B!"), logOf("""
				import A;
				import B;
				transformation Main() access A, B {
				    main() { log(useA() + useB()); }
				}
				""", Map.of("Lib", LIB, "A", """
						import Lib;
						library A access Lib { helper useA() : String { return shout('a') } }
						""", "B", """
						import Lib;
						library B access Lib { helper useB() : String { return shout('b') } }
						""")));
	}

	@Test
	@DisplayName("a selective import still hides what it does not name")
	void selectiveImport_stillHides() throws Exception {
		Map<String, String> units = Map.of("Lib", LIB, "A", """
				import Lib;
				library A access Lib {
				    helper use() : String { return shout('b') }
				    helper hidden() : String { return 'h' }
				}
				""");

		assertEquals(List.of("log: B!"), logOf("""
				from A import use;
				transformation Main() {
				    main() { log(use()); }
				}
				""", units), "what it names is visible, and works inside A");

		List<String> messages = runOf("""
				from A import use;
				transformation Main() {
				    main() { log(hidden()); }
				}
				""", units);
		assertTrue(messages.stream().anyMatch(message -> message.contains("Unknown operation: hidden")),
				String.valueOf(messages));
	}

	// ==================== Helpers ====================

	private static List<String> logOf(String source, Map<String, String> units) throws Exception {
		List<String> messages = runOf(source, units);
		assertEquals(List.of(), messages.stream().filter(m -> m.startsWith("Link error")).toList(),
				"the unit has to link");
		return messages.stream().filter(message -> message.startsWith("log: ")).toList();
	}

	private static List<String> runOf(String source, Map<String, String> units) throws Exception {
		QvtoEngine engine = engineWith(units);
		OperationalTransformation main = engine.parse(source, "Main");
		QvtoExecutionResult result = engine.execute(main, QvtoExecutionContext.of());
		return result.diagnostics().stream().map(Diagnostic::getMessage)
				.filter(message -> message != null).toList();
	}

	private static QvtoEngine engineWith(Map<String, String> units) {
		QvtoUnitResolver resolver = name -> Optional.ofNullable(units.get(name))
				.map(source -> new QvtoUnit.SourceUnit(name, URI.createURI("inline:" + name), source));
		return QvtoEngines.create(QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.addUnitResolver(resolver).unitResolverEnabled(true).build());
	}
}
