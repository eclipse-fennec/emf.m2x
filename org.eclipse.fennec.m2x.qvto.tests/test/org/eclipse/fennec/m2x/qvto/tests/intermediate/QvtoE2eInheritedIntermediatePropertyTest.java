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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.eclipse.fennec.m2x.qvto.api.BasicQvtoModelExtent;
import org.eclipse.fennec.m2x.qvto.api.QvtoConfiguration;
import org.eclipse.fennec.m2x.qvto.api.QvtoEngine;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionContext;
import org.eclipse.fennec.m2x.qvto.api.QvtoExecutionResult;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;
import org.eclipse.fennec.m2x.qvto.api.QvtoUnit;
import org.eclipse.fennec.m2x.qvto.api.QvtoUnitResolver;
import org.eclipse.fennec.m2x.qvto.engine.QvtoEngines;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * QVT v1.3 §8.2.1.4: with extension semantics "importing the module is identical to defining the
 * imported operations and types of the imported module in the importing module". An
 * {@code intermediate property} of an extended module is therefore the extending
 * transformation's own, to write and to read (#477).
 *
 * <p>Extension only. §8.2.1.4 on the other kind: with access semantics "the definitions of the
 * imported module are not inherited by the importing module".
 *
 * <p>The base may be a library. §8.4 lets any module body declare intermediate data, while
 * §8.2.1.1 gives only {@code OperationalTransformation} a feature to hold it, so a library's
 * declarations are parked on the module and read from there.
 */
class QvtoE2eInheritedIntermediatePropertyTest {

	@BeforeAll
	static void registerEcore() {
		EPackage.Registry.INSTANCE.put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
	}

	/** A base transformation declaring the intermediate property, and nothing else. */
	private static final String BASE = """
			modeltype ECORE uses ecore('%s');
			transformation Base(inout m : ECORE) {
			    intermediate property EPackage::extra : String;
			    main() {}
			}
			""".formatted(EcorePackage.eNS_URI);

	/** A library declaring the intermediate property — the form of the issue's example. */
	private static final String LIB = """
			modeltype ECORE uses ecore('%s');
			library Lib(ECORE) {
			    intermediate property EPackage::extra : String;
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
	@DisplayName("extends: an inherited intermediate property can be written and read")
	void extendsBase_propertyIsWritableAndReadable() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Base {
				    main() {
				        m.objectsOfType(EPackage)->forEach(p) {
				            p.extra := 'X';
				            log('extra=' + p.extra);
				        };
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "extra=X");
	}

	@Test
	@DisplayName("extends: the property is reached through self, with its type known at parse")
	void extendsBase_selfFormResolves() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Base {
				    main() {
				        m.objectsOfType(EPackage)->forEach(p) { log('extra=' + p.mark()); };
				    }
				    helper EPackage::mark() : String {
				        self.extra := 'X';
				        return self.extra;
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "extra=X");
	}

	@Test
	@DisplayName("extends is transitive: what a base inherits, it also defines")
	void extendsThroughTwoLevels_propertyIsVisible() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Mid {
				    main() {
				        m.objectsOfType(EPackage)->forEach(p) {
				            p.extra := 'X';
				            log('extra=' + p.extra);
				        };
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "extra=X");
	}

	@Test
	@DisplayName("access does not inherit the declarations of the imported module (§8.2.1.4)")
	void accessBase_propertyIsNotVisible() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) access Base {
				    main() {
				        m.objectsOfType(EPackage)->forEach(p) {
				            p.extra := 'X';
				        };
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertFalse(result.isSuccess(), "access is not extension: " + result.diagnostics());
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getMessage().contains("extra")),
				"" + result.diagnostics());
	}

	@Test
	@DisplayName("a name no base declares either is still reported, once the bases are linked")
	void extendsBase_aRealTypoIsStillReported() throws Exception {
		String source = """
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Base {
				    main() { m.objectsOfType(EPackage)->forEach(p) { log(p.mark()); }; }
				    helper EPackage::mark() : String { return self.nope; }
				}
				""".formatted(EcorePackage.eNS_URI);
		QvtoEngine engine = engine();

		// deferred, not forgotten: the parse cannot tell, because Base is a stub until the link
		OperationalTransformation parsed = engine.parse(source, "Main");
		QvtoExecutionResult result = engine.execute(parsed,
				QvtoExecutionContext.of(List.of(new BasicQvtoModelExtent()), Map.of()));

		assertFalse(result.isSuccess(), "" + result.diagnostics());
		assertTrue(result.diagnostics().stream()
				.anyMatch(d -> d.getMessage().contains("Unknown property (EPackage::nope)")),
				"" + result.diagnostics());
	}

	@Test
	@DisplayName("compile decides the deferred names too, not only execute")
	void extendsBase_aRealTypoIsReportedAtCompile() {
		QvtoParseException rejected = assertThrows(QvtoParseException.class, () -> engine().compile("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Base {
				    main() {}
				    helper EPackage::mark() : String { return self.nope; }
				}
				""".formatted(EcorePackage.eNS_URI), "Main"));

		assertTrue(rejected.getMessage().contains("Unknown property (EPackage::nope)"),
				rejected.getMessage());
	}

	@Test
	@DisplayName("extends a library: its intermediate property is written and read (the issue's example)")
	void extendsLibrary_propertyIsWritableAndReadable() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Lib {
				    main() {
				        m.objectsOfType(EPackage)->forEach(p) {
				            p.extra := 'X';
				            log('extra=' + p.extra);
				        };
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "extra=X");
	}

	@Test
	@DisplayName("extends a library: the property is reached through self as well")
	void extendsLibrary_selfFormResolves() throws Exception {
		QvtoExecutionResult result = run("""
				modeltype ECORE uses ecore('%s');
				transformation Main(inout m : ECORE) extends Lib {
				    main() {
				        m.objectsOfType(EPackage)->forEach(p) { log('extra=' + p.mark()); };
				    }
				    helper EPackage::mark() : String {
				        self.extra := 'X';
				        return self.extra;
				    }
				}
				""".formatted(EcorePackage.eNS_URI));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertLogged(result, "extra=X");
	}

	@Test
	@DisplayName("a library declaring an intermediate property parses")
	void intermediatePropertyInALibrary_parses() throws Exception {
		assertNotNull(engine().parse(LIB, "Lib"));
	}

	// ==================== Helpers ====================

	/** Runs the source over one empty EPackage, with {@code Base} and {@code Mid} resolvable. */
	private static QvtoExecutionResult run(String source) throws Exception {
		QvtoEngine engine = engine();
		EPackage subject = EcoreFactory.eINSTANCE.createEPackage();
		subject.setName("p");
		subject.setNsPrefix("p");
		subject.setNsURI("http://example.org/m2x/qvto/inherited-intermediate");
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
