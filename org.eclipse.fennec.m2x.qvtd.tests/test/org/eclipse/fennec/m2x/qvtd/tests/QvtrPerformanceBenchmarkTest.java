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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EAnnotation;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EPackageRegistryImpl;
import org.eclipse.fennec.m2x.model.qvtrelation.RelationalTransformation;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.eclipse.fennec.m2x.qvtd.api.QvtdConfiguration;
import org.eclipse.fennec.m2x.qvtd.api.QvtdEngine;
import org.eclipse.fennec.m2x.qvtd.api.QvtdExecutionContext;
import org.eclipse.fennec.m2x.qvtd.api.QvtdExecutionResult;
import org.eclipse.fennec.m2x.qvtd.api.QvtdModelExtent;
import org.eclipse.fennec.m2x.qvtd.engine.QvtdEngines;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * What a QVT-R run costs in seconds as the model grows (#446), the measurement of the issue:
 * {@code n} classes of ten annotations each, copied with and without a {@code when} call.
 * Excluded from the normal run ({@code benchmark} tag); numbers are of the machine, the factor
 * between the rows is of the engine — it is 4 for a run that grows with the square of the model
 * and 2 for one that grows with the model.
 *
 * <p>Each row is the median of five timed runs after half a second of warm-up, and times the
 * run alone: a single run of a few milliseconds measures the JIT and the garbage collector as
 * much as the engine.
 *
 * <p>{@code QvtrScalingTest} holds the same transformations to a count that does not depend on
 * the machine.
 */
@Tag("benchmark")
class QvtrPerformanceBenchmarkTest {

	private static final int[] SIZES = {50, 100, 200, 400, 800};

	/** Half a second of runs of a size compiles what that size runs, however small it is. */
	private static final long WARMUP_MILLIS = 500;

	private static final int REPEATS = 5;

	private static final String WITH_WHEN = """
			transformation T(source : ecore, target : ecore) {
			    top relation ClassToClass {
			        cn : String;
			        checkonly domain source s : EClass { name = cn };
			        enforce domain target t : EClass { name = cn };
			    }
			    top relation AnnotationToAnnotation {
			        an : String; sc : EClass; tc : EClass;
			        checkonly domain source s : EAnnotation { source = an, eModelElement = sc };
			        enforce domain target t : EAnnotation { source = an, eModelElement = tc };
			        when { ClassToClass(sc, tc); }
			    }
			}
			""";

	private static final String WITHOUT_WHEN = """
			transformation T(source : ecore, target : ecore) {
			    top relation ClassToClass {
			        cn : String;
			        checkonly domain source s : EClass { name = cn };
			        enforce domain target t : EClass { name = cn };
			    }
			}
			""";

	private static final String WITH_KEY = """
			transformation T(source : ecore, target : ecore) {
			    key EClass {name};
			    top relation ClassToClass {
			        cn : String;
			        checkonly domain source s : EClass { name = cn };
			        enforce domain target t : EClass { name = cn };
			    }
			}
			""";

	/** Runs before the first row, so that no table pays for compiling the engine. */
	@BeforeAll
	static void warmUpTheEngine() throws Exception {
		warmUp(WITH_WHEN, 100, 10, 2_000);
	}

	@Test
	void copyWithAWhenCall() throws Exception {
		report("a copy joined by a when call", WITH_WHEN, 10);
	}

	@Test
	void copyWithoutAWhenCall() throws Exception {
		report("the enforcement of one top relation", WITHOUT_WHEN, 0);
	}

	@Test
	void copyThatLocatesByAKey() throws Exception {
		report("the find-or-create of a key (§7.4)", WITH_KEY, 0);
	}

	private static void report(String what, String transformation, int annotations) throws Exception {
		System.out.printf("%n%s%n%-12s %-10s %-10s %s%n", what, "classes", "objects", "median", "factor");
		double previous = 0;
		for (int classes : SIZES) {
			double millis = median(transformation, classes, annotations);
			System.out.printf("%-12d %-10d %-10s %s%n", classes, classes * (annotations + 1),
					"%.1f ms".formatted(millis),
					previous <= 0 ? "" : "%.1f".formatted(millis / previous));
			previous = millis;
		}
	}

	/** The middle of the timed runs of one size, in milliseconds. */
	private static double median(String transformation, int classes, int annotations) throws Exception {
		warmUp(transformation, classes, annotations, WARMUP_MILLIS);

		long[] micros = new long[REPEATS];
		for (int repeat = 0; repeat < REPEATS; repeat++) {
			micros[repeat] = copy(transformation, classes, annotations);
		}
		Arrays.sort(micros);
		return micros[REPEATS / 2] / 1000.0;
	}

	private static void warmUp(String transformation, int classes, int annotations, long millis)
			throws Exception {
		long until = System.nanoTime() + millis * 1_000_000;
		do {
			copy(transformation, classes, annotations);
		} while (System.nanoTime() < until);
	}

	/** One run over a model of its own, in microseconds of the run: building it is not the run. */
	private static long copy(String transformation, int classes, int annotations) throws Exception {
		EPackageRegistryImpl registry = new EPackageRegistryImpl();
		registry.put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
		OclConfiguration ocl = OclConfiguration.builder(new OclParserSupport(registry)).build();
		QvtdEngine engine = QvtdEngines.create(
				QvtdConfiguration.builder(ocl).packageRegistry(registry).build());

		QvtdModelExtent target = QvtdModelExtent.of();
		RelationalTransformation parsed = engine.parse(transformation, "T");
		QvtdExecutionContext context = QvtdExecutionContext.enforce("target",
				Map.of("source", QvtdModelExtent.of(model(classes, annotations)), "target", target));

		long nanos = System.nanoTime();
		QvtdExecutionResult result = engine.execute(parsed, context);
		long micros = (System.nanoTime() - nanos) / 1_000;

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertEquals(classes, target.getContents().size());
		return micros;
	}

	private static List<EObject> model(int classes, int annotations) {
		List<EObject> roots = new ArrayList<>();
		for (int i = 0; i < classes; i++) {
			EClass eClass = EcoreFactory.eINSTANCE.createEClass();
			eClass.setName("C" + i);
			for (int a = 0; a < annotations; a++) {
				EAnnotation annotation = EcoreFactory.eINSTANCE.createEAnnotation();
				annotation.setSource("a" + a);
				eClass.getEAnnotations().add(annotation);
			}
			roots.add(eClass);
		}
		return roots;
	}
}
