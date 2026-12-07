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
package org.eclipse.fennec.m2x.qvto.tests.intermediate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.fennec.m2x.model.compiled.DependencyMode;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.eclipse.fennec.m2x.qvto.api.BasicQvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoConfiguration;
import org.eclipse.fennec.m2x.qvto.api.QvtoEngine;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionContext;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.api.QvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;
import org.eclipse.fennec.m2x.qvto.api.QvtoUnit;
import org.eclipse.fennec.m2x.qvto.api.QvtoUnitResolver;
import org.eclipse.fennec.m2x.qvto.engine.QvtoEngines;
import org.eclipse.fennec.m2x.qvto.engine.QvtoStoreUnitResolver;
import org.eclipse.fennec.m2x.unit.api.PreparedContext;
import org.eclipse.fennec.m2x.unit.api.UnitCompileOptions;
import org.eclipse.fennec.m2x.unit.api.UnitKey;
import org.eclipse.fennec.m2x.unit.api.UnitPrepareException;
import org.eclipse.fennec.m2x.unit.api.UnitStore;
import org.eclipse.fennec.m2x.unit.prepare.UnitPreparer;
import org.eclipse.fennec.m2x.unit.store.DefaultUnitStore;
import org.eclipse.fennec.m2x.unit.store.InMemoryUnitStoreBackend;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * QVT v1.3 §8.2.1.4: with extension semantics "importing the module is identical to defining the
 * imported operations and <b>types</b> of the imported module in the importing module". An
 * {@code intermediate class} is a type of the module that declares it (§8.1.10, §8.2.1.1), so a
 * transformation that extends that module names it as if it had declared it itself (#484).
 *
 * <p>Unlike an intermediate property, which is resolved by name at run time, a type name is
 * resolved while the extending unit parses — when the base is still a stub carrying no
 * classifiers. The question is deferred to the link, and answered there.
 *
 * <p>Extension only. §8.2.1.4 on the other kind: with access semantics "the definitions of the
 * imported module are not inherited by the importing module".
 */
class QvtoE2eInheritedIntermediateClassTest {

	@BeforeAll
	static void registerEcore() {
		EPackage.Registry.INSTANCE.put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
	}

	/** A base transformation declaring the intermediate class, and nothing else. */
	private static final String BASE = """
			modeltype ECORE uses ecore('%s');
			transformation Base(inout m : ECORE) {
			    intermediate class Tmp { label : String; }
			    main() {}
			}
			""".formatted(EcorePackage.eNS_URI);

	/** A library declaring the intermediate class. */
	private static final String LIB = """
			modeltype ECORE uses ecore('%s');
			library Lib(ECORE) {
			    intermediate class Tmp { label : String; }
			}
			""".formatted(EcorePackage.eNS_URI);

	/** A unit naming a type no base declares. */
	private static final String TYPO = """
			modeltype ECORE uses ecore('%s');
			transformation Main(inout m : ECORE) extends Base {
			    main() { object Nope { label := 'hello'; }; }
			}
			""".formatted(EcorePackage.eNS_URI);

	/** A base that extends {@code Base}, for the transitive case. */
	private static final String MID = """
			modeltype ECORE uses ecore('%s');
			transformation Mid(inout m : ECORE) extends Base {
			    main() {}
			}
			""".formatted(EcorePackage.eNS_URI);

	@Test
	@DisplayName("extends: an inherited intermediate class is a type for object {}")
	void extendsBase_objectExpressionResolves() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Base {
				    main() {
				        var t := object Tmp { label := 'hello'; };
				        log('label=' + t.label);
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "label=hello");
	}

	@Test
	@DisplayName("extends: a variable can be declared of that type")
	void extendsBase_variableOfThatTypeResolves() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Base {
				    main() {
				        var t : Tmp := object Tmp { label := 'hello'; };
				        log('label=' + t.label);
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "label=hello");
	}

	@Test
	@DisplayName("extends: allInstances() of an inherited intermediate class")
	void extendsBase_allInstancesResolves() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Base {
				    main() {
				        object Tmp { label := 'a'; };
				        object Tmp { label := 'b'; };
				        log('tmps=' + Tmp.allInstances()->size().repr());
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "tmps=2");
	}

	@Test
	@DisplayName("extends a library: its intermediate class resolves too")
	void extendsLibrary_resolves() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Lib {
				    main() {
				        var t := object Tmp { label := 'hello'; };
				        log('label=' + t.label);
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "label=hello");
	}

	@Test
	@DisplayName("extends is transitive: what a base inherits, it also defines")
	void extendsThroughTwoLevels_resolves() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Mid {
				    main() {
				        var t := object Tmp { label := 'hello'; };
				        log('label=' + t.label);
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "label=hello");
	}

	@Test
	@DisplayName("access does not inherit the declarations of the imported module (§8.2.1.4)")
	void accessBase_doesNotResolve() {
		// Nothing to wait for: only an extension can make a base's type this unit's own, so the
		// parse answers at once rather than deferring the name to the link.
		QvtoParseException rejected = assertThrows(QvtoParseException.class, () -> run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) access Base {
				    main() { object Tmp { label := 'hello'; }; }
				}
				""".formatted(EcorePackage.eNS_URI)));

		assertTrue(rejected.getMessage().contains("Unknown type (Tmp)"), rejected.getMessage());
	}

	@Test
	@DisplayName("a type no base declares either is still reported, once the bases are linked")
	void extendsBase_aRealTypoIsStillReported() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Base {
				    main() { object Nope { label := 'hello'; }; }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertFalse(result.isSuccess(), "" + result.diagnostics());
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains("Unknown type (Nope)")),
				"" + result.diagnostics());
	}

	@Test
	@DisplayName("compile decides the deferred type names where it has the bases: embed")
	void extendsBase_aRealTypoIsReportedAtCompile() {
		QvtoParseException rejected = assertThrows(QvtoParseException.class, () -> engine().compile(TYPO,
				"Main", UnitCompileOptions.of(DependencyMode.EMBED)));

		assertTrue(rejected.getMessage().contains("Unknown type (Nope)"), rejected.getMessage());
	}

	@Test
	@DisplayName("pin leaves the bases unbound, so prepare decides: the inherited type runs")
	void pinnedUnit_resolvesTheInheritedTypeWhenPrepared() throws Exception {
		UnitStore store = new DefaultUnitStore(new InMemoryUnitStoreBackend());
		store.put(engine().compile(BASE, "Base"));
		QvtoEngine overStore = QvtoEngines.create(QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.addUnitResolver(new QvtoStoreUnitResolver(store)).unitResolverEnabled(true).build());
		UnitKey key = store.put(overStore.compile("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Base {
				    main() {
				        var t := object Tmp { label := 'hello'; };
				        log('label=' + t.label);
				    }
				}
				""".formatted(EcorePackage.eNS_URI), "Main", UnitCompileOptions.of(DependencyMode.PIN)));

		PreparedContext prepared = UnitPreparer.withDefaults(store, overStore.unitBinder()).prepare(key);
		QvtoExecutionResult result = overStore.execute(prepared, "Main",
				QvtoExecutionContext.of(List.of(new BasicQvtoModelExtent()), Map.of()));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "label=hello");
	}

	@Test
	@DisplayName("pin: a type no base declares is reported when the unit is prepared")
	void pinnedUnit_reportsARealTypoWhenPrepared() throws Exception {
		UnitStore store = new DefaultUnitStore(new InMemoryUnitStoreBackend());
		store.put(engine().compile(BASE, "Base"));
		QvtoEngine overStore = QvtoEngines.create(QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.addUnitResolver(new QvtoStoreUnitResolver(store)).unitResolverEnabled(true).build());
		UnitKey key = store.put(overStore.compile(TYPO, "Main", UnitCompileOptions.of(DependencyMode.PIN)));

		UnitPrepareException rejected = assertThrows(UnitPrepareException.class,
				() -> UnitPreparer.withDefaults(store, overStore.unitBinder()).prepare(key));

		assertTrue(rejected.getMessage().contains("Nope"), rejected.getMessage());
	}

	@Test
	@DisplayName("compile accepts the inherited type, in every dependency mode")
	void extendsBase_compileAcceptsTheInheritedType() throws Exception {
		String source = """
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Base {
				    main() { object Tmp { label := 'hello'; }; }
				}
				""".formatted(EcorePackage.eNS_URI);
		for (DependencyMode mode : DependencyMode.values()) {
			engine().compile(source, "Main", UnitCompileOptions.of(mode));
		}
	}

	@Test
	@DisplayName("an instance of an inherited intermediate class stays out of the output model")
	void inheritedIntermediateClassInstance_staysOutOfTheOutputModel() throws Exception {
		QvtoModelExtent out = new BasicQvtoModelExtent();
		QvtoEngine engine = engine();
		QvtoExecutionResult result = engine.execute(engine.parse("""
				modeltype ECORE uses ecore('%s');
				transformation Main(out m : ECORE) extends Base {
				    main() {
				        var t := object Tmp { label := 'tmp'; };
				        object EPackage { name := t.label; };
				        log('tmps=' + Tmp.allInstances()->size().repr());
				    }
				}
				""".formatted(EcorePackage.eNS_URI), "Main"),
				QvtoExecutionContext.of(List.of(out), Map.of()));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "tmps=1");
		assertEquals(List.of("EPackage"),
				out.getContents().stream().map(e -> e.eClass().getName()).toList(),
				"§8.1.10: intermediate data does not exist outside the transformation");
	}

	// ==================== Helpers ====================

	/** Runs the source over one empty EPackage, with {@code Base}, {@code Mid} and {@code Lib}. */
	private static QvtoExecutionResult run(String source) throws Exception {
		QvtoEngine engine = engine();
		EPackage subject = EcoreFactory.eINSTANCE.createEPackage();
		subject.setName("p");
		subject.setNsPrefix("p");
		subject.setNsURI("http://example.org/m2x/qvto/inherited-intermediate-class");
		return engine.execute(engine.parse(source, "Main"), QvtoExecutionContext.of(
				List.of(new BasicQvtoModelExtent(subject)), Map.of()));
	}

	private static QvtoEngine engine() {
		return QvtoEngines.create(QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.addUnitResolver(units()).unitResolverEnabled(true).build());
	}

	private static QvtoUnitResolver units() {
		return name -> switch (name) {
			case "Base" -> Optional.of(unit(name, BASE));
			case "Mid" -> Optional.of(unit(name, MID));
			case "Lib" -> Optional.of(unit(name, LIB));
			default -> Optional.empty();
		};
	}

	private static QvtoUnit unit(String name, String source) {
		return new QvtoUnit.SourceUnit(name, URI.createURI("mem:/" + name + ".qvto"), source);
	}

	private static void assertLogged(QvtoExecutionResult result, String message) {
		assertEquals(List.of("log: " + message),
				result.diagnostics().stream().map(d -> d.getMessage())
						.filter(m -> m.startsWith("log: ")).toList());
	}
}
