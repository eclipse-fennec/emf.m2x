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
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.DynamicEObjectImpl;
import org.eclipse.emf.ecore.impl.EFactoryImpl;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What a run costs as the model grows (#446).
 *
 * <p>The seconds a run takes are of the machine; what it does to answer a question is of the
 * engine, and that is what these tests count. Two counts say whether a run grows with the model
 * or with its square: how often the engine reads a whole extent to collect the instances of a
 * class, and how often it reads a property of a model object to see whether an object matches.
 * Both used to double when the model doubled — a scan per binding — so a copy of a few thousand
 * objects took seconds.
 *
 * <p>{@code QvtrPerformanceBenchmarkTest} measures the same transformation of the issue in
 * seconds, over Ecore.
 */
class QvtrScalingTest {

	private static final String NS_URI = "http://example.org/m2x/qvtr-scaling/1.0";

	/** The transformation of #446: a relation per type, the second joined by a when call. */
	private static final String WITH_WHEN = """
			transformation T(source : notes, target : notes) {
			    top relation KlassToKlass {
			        kn : String;
			        checkonly domain source s : Klass { name = kn };
			        enforce domain target t : Klass { name = kn };
			    }
			    top relation NoteToNote {
			        body : String; sk : Klass; tk : Klass;
			        checkonly domain source s : Note { text = body, klass = sk };
			        enforce domain target t : Note { text = body, klass = tk };
			        when { KlassToKlass(sk, tk); }
			    }
			}
			""";

	/** The copy of §7.4: the object to enforce is the one the key names, found or created. */
	private static final String WITH_KEY = """
			transformation T(source : notes, target : notes) {
			    key Klass {name};
			    top relation KlassToKlass {
			        kn : String;
			        checkonly domain source s : Klass { name = kn };
			        enforce domain target t : Klass { name = kn };
			    }
			}
			""";

	/** The same copy without the when call and without the join: the enforcement alone. */
	private static final String WITHOUT_WHEN = """
			transformation T(source : notes, target : notes) {
			    top relation KlassToKlass {
			        kn : String;
			        checkonly domain source s : Klass { name = kn };
			        enforce domain target t : Klass { name = kn };
			    }
			}
			""";

	@Test
	@DisplayName("#446: twice the model is not four times the work, with a when call")
	void aCopyJoinedByAWhenCall() throws Exception {
		Run small = copy(WITH_WHEN, 50, 10);
		Run large = copy(WITH_WHEN, 100, 10);

		assertGrowsWithTheModel(small, large);
	}

	@Test
	@DisplayName("#446: twice the model is not four times the work, with a key")
	void aCopyThatLocatesByAKey() throws Exception {
		Run small = copy(WITH_KEY, 200, 0);
		Run large = copy(WITH_KEY, 400, 0);

		assertGrowsWithTheModel(small, large);
	}

	@Test
	@DisplayName("#446: twice the model is not four times the work, enforcing alone")
	void theEnforcementOfOneTopRelation() throws Exception {
		Run small = copy(WITHOUT_WHEN, 200, 0);
		Run large = copy(WITHOUT_WHEN, 400, 0);

		assertGrowsWithTheModel(small, large);
	}

	/**
	 * Twice the model is at most about twice the work: a run that grows with the model passes
	 * with room to spare, one that grows with its square is four times as much and does not.
	 */
	private static void assertGrowsWithTheModel(Run small, Run large) {
		assertTrue(large.reads() <= Math.max(8, small.reads() * 3 / 2),
				() -> "reading whole extents: " + small + " -> " + large);
		assertTrue(large.propertyReads() <= small.propertyReads() * 5 / 2,
				() -> "reading the properties of model objects: " + small + " -> " + large);
	}

	/** What one run did, with the model it copied. */
	private record Run(int klasses, int notes, long reads, long propertyReads) {
		@Override
		public String toString() {
			return klasses + " klasses x " + notes + " notes: " + reads + " extent reads, "
					+ propertyReads + " property reads";
		}
	}

	private static Run copy(String transformation, int klasses, int notes) throws Exception {
		CountingFactory factory = new CountingFactory();
		EPackage notesPackage = metamodel(factory);
		EPackageRegistryImpl registry = new EPackageRegistryImpl();
		registry.put(NS_URI, notesPackage);
		registry.put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
		OclConfiguration ocl = OclConfiguration.builder(new OclParserSupport(registry)).build();
		QvtdEngine engine = QvtdEngines.create(
				QvtdConfiguration.builder(ocl).packageRegistry(registry).build());

		CountingExtent source = new CountingExtent(model(notesPackage, klasses, notes));
		CountingExtent target = new CountingExtent(List.of());
		factory.count = true;
		RelationalTransformation parsed = engine.parse(transformation, "T");
		QvtdExecutionResult result = engine.execute(parsed, QvtdExecutionContext.enforce("target",
				Map.of("source", source, "target", target)));
		factory.count = false;

		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
		assertEquals(klasses, target.contents.size(), "every Klass is copied, as a root");
		assertEquals(klasses * notes, nested(target.contents), "every Note is copied, under its Klass");
		return new Run(klasses, notes, source.reads + target.reads, factory.reads);
	}

	// ==================== The model, and what counts what ====================

	/** An extent that counts how often the engine reads it whole. */
	private static final class CountingExtent implements QvtdModelExtent {

		private final List<EObject> contents;
		private long reads;

		CountingExtent(List<EObject> initial) {
			this.contents = new ArrayList<>(initial);
		}

		@Override
		public List<EObject> getContents() {
			reads++;
			return contents;
		}

		@Override
		public void setContents(List<? extends EObject> newContents) {
			contents.clear();
			contents.addAll(newContents);
		}

		@Override
		public void add(EObject object) {
			contents.add(object);
		}
	}

	/** A factory whose objects count the property reads of the run. */
	private static final class CountingFactory extends EFactoryImpl {

		private long reads;
		private boolean count;

		@Override
		public EObject create(EClass eClass) {
			DynamicEObjectImpl object = new DynamicEObjectImpl(eClass) {
				@Override
				public Object eGet(EStructuralFeature feature, boolean resolve) {
					if (count) {
						reads++;
					}
					return super.eGet(feature, resolve);
				}
			};
			return object;
		}
	}

	/** {@code Klass { name, notes }} and {@code Note { text, klass }}, notes held by their klass. */
	private static EPackage metamodel(CountingFactory factory) {
		EPackage notes = EcoreFactory.eINSTANCE.createEPackage();
		notes.setName("notes");
		notes.setNsPrefix("notes");
		notes.setNsURI(NS_URI);
		notes.setEFactoryInstance(factory);

		EClass klass = EcoreFactory.eINSTANCE.createEClass();
		klass.setName("Klass");
		EAttribute name = EcoreFactory.eINSTANCE.createEAttribute();
		name.setName("name");
		name.setEType(EcorePackage.Literals.ESTRING);
		klass.getEStructuralFeatures().add(name);

		EClass note = EcoreFactory.eINSTANCE.createEClass();
		note.setName("Note");
		EAttribute text = EcoreFactory.eINSTANCE.createEAttribute();
		text.setName("text");
		text.setEType(EcorePackage.Literals.ESTRING);
		note.getEStructuralFeatures().add(text);

		EReference held = EcoreFactory.eINSTANCE.createEReference();
		held.setName("notes");
		held.setEType(note);
		held.setContainment(true);
		held.setUpperBound(-1);
		klass.getEStructuralFeatures().add(held);
		EReference owner = EcoreFactory.eINSTANCE.createEReference();
		owner.setName("klass");
		owner.setEType(klass);
		owner.setEOpposite(held);
		held.setEOpposite(owner);
		note.getEStructuralFeatures().add(owner);

		notes.getEClassifiers().add(klass);
		notes.getEClassifiers().add(note);
		return notes;
	}

	private static List<EObject> model(EPackage notesPackage, int klasses, int notes) {
		EClass klass = (EClass) notesPackage.getEClassifier("Klass");
		EClass note = (EClass) notesPackage.getEClassifier("Note");
		List<EObject> roots = new ArrayList<>();
		for (int k = 0; k < klasses; k++) {
			EObject instance = notesPackage.getEFactoryInstance().create(klass);
			instance.eSet(klass.getEStructuralFeature("name"), "K" + k);
			@SuppressWarnings("unchecked")
			List<EObject> held = (List<EObject>) instance.eGet(klass.getEStructuralFeature("notes"));
			for (int n = 0; n < notes; n++) {
				EObject text = notesPackage.getEFactoryInstance().create(note);
				text.eSet(note.getEStructuralFeature("text"), "n" + n);
				held.add(text);
			}
			roots.add(instance);
		}
		return roots;
	}

	private static long nested(List<EObject> roots) {
		return roots.stream().mapToLong(root -> root.eContents().size()).sum();
	}
}
