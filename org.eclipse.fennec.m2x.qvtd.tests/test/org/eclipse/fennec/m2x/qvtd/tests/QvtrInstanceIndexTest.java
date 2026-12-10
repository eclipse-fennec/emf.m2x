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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The instances a run is offered are the instances the model holds (#446).
 *
 * <p>A domain used to be matched by reading the whole extent each time; it is matched against an
 * index now, kept current while the run creates objects and writes their properties. What the
 * index answers has to be what the scan answered: an object the run created a moment ago is
 * found, a property written after the object was created is found under the value it has now,
 * and nothing is created twice because the index missed what is already there.
 */
class QvtrInstanceIndexTest {

	private static final String NS_URI = "http://example.org/m2x/qvtr-index/1.0";

	private static final String COPY = """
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

	private EPackage notes;
	private EClass klass;
	private EClass note;
	private QvtdEngine engine;

	@BeforeEach
	void setUp() {
		notes = metamodel();
		klass = (EClass) notes.getEClassifier("Klass");
		note = (EClass) notes.getEClassifier("Note");
		EPackageRegistryImpl registry = new EPackageRegistryImpl();
		registry.put(NS_URI, notes);
		registry.put(EcorePackage.eNS_URI, EcorePackage.eINSTANCE);
		OclConfiguration ocl = OclConfiguration.builder(new OclParserSupport(registry)).build();
		engine = QvtdEngines.create(QvtdConfiguration.builder(ocl).packageRegistry(registry).build());
	}

	@Test
	@DisplayName("#446: a Klass the run created a moment ago is what its notes are attached to")
	void anObjectCreatedByAnEarlierRelationIsFound() throws Exception {
		QvtdModelExtent target = QvtdModelExtent.of();
		run(source(2, 2), target);

		assertEquals(2, target.getContents().size());
		for (EObject copied : target.getContents()) {
			List<EObject> held = held(copied);
			assertEquals(2, held.size(), "both notes of the klass are copied under it");
			for (EObject copiedNote : held) {
				assertSame(copied, copiedNote.eGet(note.getEStructuralFeature("klass")),
						"the note belongs to the Klass this run created, not to another");
			}
		}
	}

	@Test
	@DisplayName("#446: a second run into the same target creates nothing a second time")
	void aSecondRunCreatesNothing() throws Exception {
		QvtdModelExtent target = QvtdModelExtent.of();
		run(source(3, 2), target);
		List<EObject> afterFirst = List.copyOf(target.getContents());

		run(source(3, 2), target);

		assertEquals(afterFirst, target.getContents(),
				"everything matched what is already there, so the run created nothing");
		assertEquals(6, afterFirst.stream().mapToLong(k -> held(k).size()).sum());
	}

	@Test
	@DisplayName("#446: a target object that is already there is the one the run uses")
	void anExistingTargetObjectIsReused() throws Exception {
		EObject existing = create(klass, "name", "K0");
		QvtdModelExtent target = QvtdModelExtent.of(existing);

		run(source(2, 1), target);

		assertEquals(2, target.getContents().size(), "only the Klass that was missing is created");
		assertSame(existing, target.getContents().get(0));
		assertEquals(1, held(existing).size(), "the note of K0 is created under the object that was there");
	}

	@Test
	@DisplayName("#446: notes of one text under different klasses stay with their own klass")
	void objectsThatShareAValueAreToldApartByTheOther() throws Exception {
		QvtdModelExtent target = QvtdModelExtent.of();
		// every klass has a note of the same text: only the klass tells the notes apart
		run(source(3, 1), target);

		assertEquals(3, target.getContents().size());
		for (EObject copied : target.getContents()) {
			assertEquals(1, held(copied).size(),
					() -> "one note under " + copied.eGet(klass.getEStructuralFeature("name"))
							+ ", not the notes of the others");
		}
	}

	// ==================== Fixture ====================

	private void run(List<EObject> source, QvtdModelExtent target) throws Exception {
		RelationalTransformation parsed = engine.parse(COPY, "T");
		QvtdExecutionResult result = engine.execute(parsed, QvtdExecutionContext.enforce("target",
				Map.of("source", QvtdModelExtent.of(source), "target", target)));
		assertTrue(result.isSuccess(), () -> "diagnostics: " + result.diagnostics());
	}

	@SuppressWarnings("unchecked")
	private List<EObject> held(EObject aKlass) {
		return (List<EObject>) aKlass.eGet(klass.getEStructuralFeature("notes"));
	}

	private EObject create(EClass type, String feature, String value) {
		EObject object = notes.getEFactoryInstance().create(type);
		object.eSet(type.getEStructuralFeature(feature), value);
		return object;
	}

	/** {@code klasses} Klasses named K0…, each holding {@code notes} Notes texted n0…. */
	private List<EObject> source(int klasses, int notesPerKlass) {
		List<EObject> roots = new ArrayList<>();
		for (int k = 0; k < klasses; k++) {
			EObject instance = create(klass, "name", "K" + k);
			List<EObject> held = held(instance);
			for (int n = 0; n < notesPerKlass; n++) {
				held.add(create(note, "text", "n" + n));
			}
			roots.add(instance);
		}
		return roots;
	}

	private static EPackage metamodel() {
		EPackage notes = EcoreFactory.eINSTANCE.createEPackage();
		notes.setName("notes");
		notes.setNsPrefix("notes");
		notes.setNsURI(NS_URI);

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
}
