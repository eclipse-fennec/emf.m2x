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
package org.eclipse.fennec.m2x.qvtd.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fennec.m2x.model.qvtbase.Rule;
import org.eclipse.fennec.m2x.model.qvtrelation.RelationalTransformation;
import org.eclipse.fennec.m2x.qvtd.api.QvtdExecutionResult;
import org.eclipse.fennec.m2x.qvtd.api.QvtdModelExtent;
import org.eclipse.fennec.m2x.qvtd.api.QvtdParseException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * §7.11.1.4: "A rule may conditionally override another rule. The overriding rule is executed in
 * place of the overridden rule when the overriding conditions are satisfied" — its when clause
 * and the patterns of its non-target domains (decided in #356); "An abstract rule is never
 * matched directly and so never executes directly".
 */
class QvtdOverridesTest extends AbstractQvtdEngineTest {

	private static List<String> schemas(String source, String... packages) throws QvtdParseException {
		QvtdModelExtent uml = QvtdModelExtent.of();
		for (String name : packages) {
			uml.getContents().add(createPackage(name));
		}
		QvtdModelExtent rdbms = emptyExtent();
		QvtdExecutionResult result = executeEnforce(source, "rdbms", Map.of("uml", uml, "rdbms", rdbms));
		assertTrue(result.isSuccess(), "" + result.diagnostics());
		return rdbms.getContents().stream().map(o -> getName(o)).sorted().toList();
	}

	private static Rule rule(RelationalTransformation t, String name) {
		return t.getRule().stream().filter(r -> name.equals(r.getName())).findFirst().orElseThrow();
	}

	@Test
	@DisplayName("where the overriding when clause is false, the overridden relation runs")
	void overrides_conditionFalse_baseRuns() throws QvtdParseException {
		assertEquals(List.of("HR", "OVER"), schemas("""
				transformation T(uml : simpleuml, rdbms : simplerdbms) {
					top relation Base {
						pn : String;
						checkonly domain uml p : Package { name = pn };
						enforce domain rdbms s : Schema { name = pn };
					}
					top relation Over overrides Base {
						pn : String;
						checkonly domain uml p : Package { name = pn };
						enforce domain rdbms s : Schema { name = 'OVER' };
						when { pn = 'Special'; }
					}
				}
				""", "HR", "Special"));
	}

	@Test
	@DisplayName("a stricter source pattern is an overriding condition too")
	void overrides_sourcePattern_isACondition() throws QvtdParseException {
		assertEquals(List.of("HR", "OVER"), schemas("""
				transformation T(uml : simpleuml, rdbms : simplerdbms) {
					top relation Base {
						pn : String;
						checkonly domain uml p : Package { name = pn };
						enforce domain rdbms s : Schema { name = pn };
					}
					top relation Over overrides Base {
						checkonly domain uml p : Package { name = 'Special' };
						enforce domain rdbms s : Schema { name = 'OVER' };
					}
				}
				""", "HR", "Special"));
	}

	private static String called(String sub, String over) {
		return """
				transformation T(uml : simpleuml, rdbms : simplerdbms) {
					top relation PackageToSchema {
						pn : String;
						checkonly domain uml p : Package { name = pn };
						enforce domain rdbms s : Schema { name = pn };
						where { Sub(p, s); }
					}
					%s
					%s
				}
				""".formatted(sub, over);
	}

	private static List<String> tables(String source, String packageName) throws QvtdParseException {
		QvtdModelExtent rdbms = emptyExtent();
		QvtdExecutionResult result = executeEnforce(source, "rdbms",
				Map.of("uml", QvtdModelExtent.of(createPackage(packageName)), "rdbms", rdbms));
		assertTrue(result.isSuccess(), "" + result.diagnostics());
		EObject schema = rdbms.getContents().get(0);
		return getTables(schema).stream().map(t -> getName(t)).toList();
	}

	private static String sub(String modifiers, String name, String table, String when) {
		return """
				%s relation %s {
					checkonly domain uml p : Package {};
					enforce domain rdbms s : Schema { ownedTable = t : Table { name = '%s' } };
					%s
				}
				""".formatted(modifiers, name, table, when);
	}

	@Test
	@DisplayName("a call from where reaches the overriding relation")
	void overrides_whereCall_dispatchesToOverriding() throws QvtdParseException {
		assertEquals(List.of("over"), tables(called(sub("", "Sub", "base", ""), sub("", "SubOver overrides Sub", "over", "")), "HR"));
	}

	@Test
	@DisplayName("a call reaches the overriding relation even where the overridden relation's own pattern does not match")
	void overrides_whereCall_dispatchesBeforeOwnPattern() throws QvtdParseException {
		String sub = """
				relation Sub {
					checkonly domain uml p : Package { name = 'NEVER' };
					enforce domain rdbms s : Schema { ownedTable = t : Table { name = 'base' } };
				}
				""";
		assertEquals(List.of("over"), tables(called(sub, sub("", "SubOver overrides Sub", "over", "")), "HR"));
	}

	@Test
	@DisplayName("a call of an abstract relation runs the relation overriding it")
	void abstract_calledWithOverride_runsOverriding() throws QvtdParseException {
		assertEquals(List.of("fromB"), tables(called(sub("abstract", "Sub", "fromAbstract", ""),
				sub("", "B overrides Sub", "fromB", "")), "HR"));
	}

	@Test
	@DisplayName("a call of an abstract relation that no override applies to is an error")
	void abstract_calledWithoutOverride_diagnostic() throws QvtdParseException {
		String source = called(sub("abstract", "Sub", "fromAbstract", ""),
				sub("", "B overrides Sub", "fromB", "when { p.name = 'X'; }"));
		QvtdModelExtent rdbms = emptyExtent();
		QvtdExecutionResult result = executeEnforce(source, "rdbms",
				Map.of("uml", QvtdModelExtent.of(createPackage("Y")), "rdbms", rdbms));
		assertTrue(result.diagnostics().stream().anyMatch(d -> d.getSeverity() == Diagnostic.ERROR
				&& d.getMessage().contains("Abstract relation 'Sub' is called, but no relation overriding it applies to p = Package 'Y'")),
				"" + result.diagnostics());
		assertEquals(List.of(), getTables(rdbms.getContents().get(0)), "the abstract relation did not run");
	}

	@Test
	@DisplayName("a relation may override a relation it inherits through extends")
	void overrides_acrossExtends() throws QvtdParseException {
		String source = """
				transformation Base(uml : simpleuml, rdbms : simplerdbms) {
					top relation R {
						pn : String;
						checkonly domain uml p : Package { name = pn };
						enforce domain rdbms s : Schema { name = pn };
					}
				}
				transformation T(uml : simpleuml, rdbms : simplerdbms) extends Base {
					top relation R2 overrides R {
						pn : String;
						checkonly domain uml p : Package { name = pn };
						enforce domain rdbms s : Schema { name = pn.toUpper() };
					}
				}
				""";
		RelationalTransformation t = parse(source);
		assertSame(rule(t, "R"), rule(t, "R2").getOverrides(), "the inherited R, in T");
		assertEquals(List.of("HR"), schemas(source, "hr"));
	}

	@Test
	@DisplayName("overriding a relation that does not exist is a positioned parse error")
	void overrides_unknownName_parseError() {
		QvtdParseException e = assertThrows(QvtdParseException.class, () -> parse("""
				transformation T(uml : simpleuml, rdbms : simplerdbms) {
					top relation R overrides Nope {
						checkonly domain uml p : Package {};
						enforce domain rdbms s : Schema {};
					}
				}
				"""));
		assertTrue(e.getMessage().contains("Relation 'R' overrides 'Nope', which is no relation of its transformation"),
				e.getMessage());
		assertTrue(e.getErrors().stream().anyMatch(d -> d.getLine() == 2), "" + e.getErrors());
	}

	// ── checking ──

	@Test
	@DisplayName("checking: a non-top overriding relation is checked for the bindings it applies to")
	void checkOnly_nonTopOverriding_checked() throws QvtdParseException {
		String source = """
				transformation T(uml : simpleuml, rdbms : simplerdbms) {
					top relation Base {
						pn : String;
						checkonly domain uml p : Package { name = pn };
						checkonly domain rdbms s : Schema { name = pn };
					}
					relation Over overrides Base {
						pn : String;
						checkonly domain uml p : Package { name = pn };
						checkonly domain rdbms s : Schema { name = 'OVER' };
						when { pn = 'Special'; }
					}
				}
				""";
		QvtdExecutionResult result = executeCheckOnly(source, Map.of(
				"uml", QvtdModelExtent.of(createPackage("HR"), createPackage("Special")),
				"rdbms", QvtdModelExtent.of(schema("HR"))));
		List<String> inconsistencies = result.diagnostics().stream()
				.filter(d -> d.getCode() == QvtdExecutionResult.INCONSISTENCY).map(Diagnostic::getMessage).toList();
		assertEquals(1, inconsistencies.size(), "" + result.diagnostics());
		assertTrue(inconsistencies.get(0).contains("Relation 'Over' does not hold in direction 'rdbms': no match for p = Package 'Special'"),
				inconsistencies.get(0));
	}

	private static String checkedCall() {
		return """
				transformation T(uml : simpleuml, rdbms : simplerdbms) {
					top relation PackageToSchema {
						pn : String;
						checkonly domain uml p : Package { name = pn };
						checkonly domain rdbms s : Schema { name = pn };
						where { Sub(p, s); }
					}
					abstract relation Sub {
						checkonly domain uml p : Package {};
						checkonly domain rdbms s : Schema { ownedTable = t : Table { name = 'base' } };
					}
					relation SubOver overrides Sub {
						checkonly domain uml p : Package {};
						checkonly domain rdbms s : Schema { ownedTable = t : Table { name = 'over' } };
					}
				}
				""";
	}

	private static QvtdExecutionResult checkWithTable(String table) throws QvtdParseException {
		EObject schema = schema("HR");
		EObject t = EcoreUtil.create(ecoreHelper.getEClass(rdbmsPackage, "Table"));
		t.eSet(t.eClass().getEStructuralFeature("name"), table);
		getTables(schema).add(t);
		return executeCheckOnly(checkedCall(), Map.of("uml", QvtdModelExtent.of(createPackage("HR")),
				"rdbms", QvtdModelExtent.of(schema)));
	}

	@Test
	@DisplayName("checking: a where call holds through the overriding relation")
	void checkOnly_whereCall_holdsThroughOverriding() throws QvtdParseException {
		QvtdExecutionResult result = checkWithTable("over");
		assertTrue(result.isConsistent(), "" + result.diagnostics());
	}

	@Test
	@DisplayName("checking: an abstract relation does not hold directly")
	void checkOnly_whereCall_abstractNeverHoldsDirectly() throws QvtdParseException {
		QvtdExecutionResult result = checkWithTable("base");
		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertFalse(result.isConsistent(), "only SubOver's Table would make the call hold: " + result.diagnostics());
	}

	// ── A when call of a relation that is overridden (#447) ───────────

	/**
	 * §7.2.1: a when call asks whether the relation "holds" between its arguments, and
	 * §7.11.1.4 has the overriding rule "executed in place of the overridden rule" — so where
	 * it ran, the relation it overrides holds. The trace of the overriding relation answers the
	 * call, as it does for a where call and for a check (#356).
	 */
	private static String whenCalling(String called, String... relations) {
		return """
				transformation T(uml : simpleuml, rdbms : simplerdbms) {
					%s
					top relation ClassToTable {
						cn : String;
						p : Package;
						s : Schema;
						checkonly domain uml c : Class { owningPackage = p, name = cn };
						enforce domain rdbms t : Table { schema = s, name = cn };
						when { %s(p, s); }
					}
				}
				""".formatted(String.join("\n", relations), called);
	}

	/** The abstract relation of the issue, and the relation that overrides it. */
	private static final String NAMED_TO_NAMED = """
			top abstract relation NamedToNamed {
				checkonly domain uml p : Package {};
				enforce domain rdbms s : Schema {};
			}
			""";

	private static final String PACKAGE_TO_SCHEMA = """
			top relation PackageToSchema overrides NamedToNamed {
				pn : String;
				checkonly domain uml q : Package { name = pn };
				enforce domain rdbms r : Schema { name = pn };
			}
			""";

	/** Packages with the classes they own: name → class names. */
	private static QvtdModelExtent packagesWithClasses(Map<String, List<String>> packages) {
		QvtdModelExtent extent = QvtdModelExtent.of();
		packages.forEach((name, classes) -> {
			EObject pkg = createPackage(name);
			extent.getContents().add(pkg);
			classes.forEach(className -> addClassToPackage(pkg, createClass(className, null)));
		});
		return extent;
	}

	/** What the run wrote: each schema with the tables under it. */
	private static Map<String, List<String>> layout(QvtdModelExtent rdbms) {
		Map<String, List<String>> layout = new TreeMap<>();
		for (EObject schema : rdbms.getContents()) {
			if ("Schema".equals(schema.eClass().getName())) {
				layout.put(getName(schema), getTables(schema).stream().map(t -> getName(t)).sorted().toList());
			}
		}
		return layout;
	}

	private static Map<String, List<String>> enforced(String source, Map<String, List<String>> packages)
			throws QvtdParseException {
		QvtdModelExtent rdbms = emptyExtent();
		QvtdExecutionResult result = executeEnforce(source, "rdbms",
				Map.of("uml", packagesWithClasses(packages), "rdbms", rdbms));
		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertEquals(List.of(), result.diagnostics(), "nothing to report");
		return layout(rdbms);
	}

	@Test
	@DisplayName("a when call of an abstract relation holds where the overriding relation ran")
	void when_abstractRelation_holdsThroughOverriding() throws QvtdParseException {
		assertEquals(Map.of("HR", List.of("Employee"), "Sales", List.of("Order")),
				enforced(whenCalling("NamedToNamed", NAMED_TO_NAMED, PACKAGE_TO_SCHEMA),
						Map.of("HR", List.of("Employee"), "Sales", List.of("Order"))));
	}

	@Test
	@DisplayName("the when call binds the roots of the overriding relation by position, under its own names")
	void when_abstractRelation_bindsOverridingRootsByPosition() throws QvtdParseException {
		// NamedToNamed names its roots p and s, PackageToSchema names them q and r: a table
		// lands under the schema of its own package, not under the first one recorded.
		assertEquals(Map.of("HR", List.of("Employee"), "Sales", List.of("Invoice", "Order")),
				enforced(whenCalling("NamedToNamed", NAMED_TO_NAMED, PACKAGE_TO_SCHEMA),
						Map.of("HR", List.of("Employee"), "Sales", List.of("Order", "Invoice"))));
	}

	@Test
	@DisplayName("a when call of a concrete relation holds where a relation overriding it ran")
	void when_concreteRelation_holdsThroughOverriding() throws QvtdParseException {
		String base = """
				top relation NamedToNamed {
					pn : String;
					checkonly domain uml p : Package { name = pn };
					enforce domain rdbms s : Schema { name = pn };
				}
				""";
		String over = """
				top relation PackageToSchema overrides NamedToNamed {
					pn : String;
					checkonly domain uml q : Package { name = pn };
					enforce domain rdbms r : Schema { name = pn.toUpper() };
					when { pn = 'Sales'; }
				}
				""";
		// HR is the base relation's own trace, SALES the overriding relation's
		assertEquals(Map.of("HR", List.of("Employee"), "SALES", List.of("Order")),
				enforced(whenCalling("NamedToNamed", base, over),
						Map.of("HR", List.of("Employee"), "Sales", List.of("Order"))));
	}

	@Test
	@DisplayName("a when call holds through a relation that overrides an overriding relation")
	void when_abstractRelation_holdsThroughChainOfOverrides() throws QvtdParseException {
		String middle = """
				top abstract relation PackageToSchema overrides NamedToNamed {
					checkonly domain uml q : Package {};
					enforce domain rdbms r : Schema {};
				}
				""";
		String leaf = """
				top relation NamedPackageToSchema overrides PackageToSchema {
					pn : String;
					checkonly domain uml u : Package { name = pn };
					enforce domain rdbms v : Schema { name = pn };
				}
				""";
		assertEquals(Map.of("HR", List.of("Employee")),
				enforced(whenCalling("NamedToNamed", NAMED_TO_NAMED, middle, leaf),
						Map.of("HR", List.of("Employee"))));
	}

	@Test
	@DisplayName("the relations may be declared in any order (§7.2.2)")
	void when_abstractRelation_declaredAfterTheCaller() throws QvtdParseException {
		String source = """
				transformation T(uml : simpleuml, rdbms : simplerdbms) {
					top relation ClassToTable {
						cn : String;
						p : Package;
						s : Schema;
						checkonly domain uml c : Class { owningPackage = p, name = cn };
						enforce domain rdbms t : Table { schema = s, name = cn };
						when { NamedToNamed(p, s); }
					}
					%s
					%s
				}
				""".formatted(NAMED_TO_NAMED, PACKAGE_TO_SCHEMA);
		assertEquals(Map.of("HR", List.of("Employee")), enforced(source, Map.of("HR", List.of("Employee"))));
	}

	@Test
	@DisplayName("checking: a when call holds through the overriding relation")
	void checkOnly_whenCall_holdsThroughOverriding() throws QvtdParseException {
		String source = whenCalling("NamedToNamed", NAMED_TO_NAMED, PACKAGE_TO_SCHEMA)
				.replace("enforce domain rdbms t : Table", "checkonly domain rdbms t : Table");
		EObject hr = createPackage("HR");
		addClassToPackage(hr, createClass("Employee", null));
		EObject schema = schema("HR");
		EObject table = EcoreUtil.create(ecoreHelper.getEClass(rdbmsPackage, "Table"));
		table.eSet(table.eClass().getEStructuralFeature("name"), "Employee");
		getTables(schema).add(table);

		QvtdExecutionResult result = executeCheckOnly(source,
				Map.of("uml", QvtdModelExtent.of(hr), "rdbms", QvtdModelExtent.of(schema)));

		assertTrue(result.isSuccess(), "" + result.diagnostics());
		assertTrue(result.isConsistent(), "the when call holds through PackageToSchema: " + result.diagnostics());
	}

	private static EObject schema(String name) {
		EObject schema = EcoreUtil.create(ecoreHelper.getEClass(rdbmsPackage, "Schema"));
		schema.eSet(schema.eClass().getEStructuralFeature("name"), name);
		return schema;
	}
}
