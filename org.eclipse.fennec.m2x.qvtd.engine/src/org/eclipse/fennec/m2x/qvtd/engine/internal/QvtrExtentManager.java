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
package org.eclipse.fennec.m2x.qvtd.engine.internal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.util.EContentAdapter;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fennec.m2x.model.qvtbase.TypedModel;
import org.eclipse.fennec.m2x.model.qvtrelation.RelationalTransformation;
import org.eclipse.fennec.m2x.qvtd.api.QvtdExecutionContext;
import org.eclipse.fennec.m2x.qvtd.api.QvtdModelExtent;

/**
 * Manages the mapping between {@link TypedModel} declarations and runtime
 * {@link QvtdModelExtent} instances.
 *
 * <p>Provides type-based lookup for pattern matching: given an {@link EClass},
 * returns all instances (including subtypes) from the corresponding extent.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
public class QvtrExtentManager {

	private final Map<String, QvtdModelExtent> extentsByName;
	private final String targetModelName;
	/**
	 * The copies of models that are source and target at once: matching a source domain reads
	 * the state before the run, enforcing writes the model itself (§7.7, #353).
	 */
	private final Map<String, QvtdModelExtent> sourceSnapshots = new HashMap<>();
	private boolean matchingSources;

	/** The instances of each extent by class, as long as the run lasts (#446). */
	private final Map<QvtdModelExtent, ExtentIndex> indexes = new IdentityHashMap<>();

	/**
	 * Creates the extent manager by binding transformation TypedModel names
	 * to the runtime model extents from the execution context.
	 *
	 * @param transformation the parsed transformation
	 * @param context the execution context with named model extents
	 */
	public QvtrExtentManager(RelationalTransformation transformation,
			QvtdExecutionContext context) {
		Objects.requireNonNull(transformation, "transformation must not be null");
		Objects.requireNonNull(context, "context must not be null");
		this.extentsByName = new HashMap<>(context.modelExtents());
		this.targetModelName = context.targetModelName();
	}

	/**
	 * Returns the model extent for the given TypedModel.
	 *
	 * @param typedModel the typed model declaration
	 * @return the model extent
	 * @throws IllegalArgumentException if no extent is bound for the model name
	 */
	public QvtdModelExtent getExtent(TypedModel typedModel) {
		Objects.requireNonNull(typedModel, "typedModel must not be null");
		String name = typedModel.getName();
		QvtdModelExtent extent = extentsByName.get(name);
		if (extent == null) {
			throw new IllegalArgumentException(
					"No model extent bound for TypedModel '%s'. Available: %s"
							.formatted(name, extentsByName.keySet()));
		}
		return extent;
	}

	/**
	 * Returns whether the given TypedModel is the target (enforce) model.
	 *
	 * @param typedModel the typed model
	 * @return {@code true} if this is the target model
	 */
	public boolean isTargetModel(TypedModel typedModel) {
		return targetModelName != null && targetModelName.equals(typedModel.getName());
	}

	/**
	 * Collects all instances of the given EClass (including subtypes) from
	 * the model extent bound to the given TypedModel.
	 *
	 * @param typedModel the typed model to search in
	 * @param eClass the type to match
	 * @return list of matching instances, never {@code null}
	 */
	public List<EObject> allInstances(TypedModel typedModel, EClass eClass) {
		Objects.requireNonNull(eClass, "eClass must not be null");
		return indexOf(extentFor(typedModel)).instances(eClass);
	}

	/** The extent a domain of this model matches: its snapshot while sources are matched. */
	private QvtdModelExtent extentFor(TypedModel typedModel) {
		QvtdModelExtent snapshot = matchingSources ? sourceSnapshots.get(typedModel.getName()) : null;
		return snapshot != null ? snapshot : getExtent(typedModel);
	}

	/**
	 * The instances of a class in every model of the run — where a template that stands as a
	 * predicate, outside any domain, is matched (#361).
	 *
	 * @param eClass the type to match
	 * @return the instances, never {@code null}
	 */
	public List<EObject> allInstances(EClass eClass) {
		Objects.requireNonNull(eClass, "eClass must not be null");
		List<EObject> result = new ArrayList<>();
		for (QvtdModelExtent extent : extentsByName.values()) {
			result.addAll(indexOf(extent).instances(eClass));
		}
		return result;
	}

	/**
	 * The instances of a class in the model the object belongs to — where the owner of a
	 * non-navigable opposite role is looked for (§7.3, #355).
	 *
	 * @param object the object whose model is searched
	 * @param eClass the type to match
	 * @return the instances, never {@code null}
	 */
	public List<EObject> instancesBeside(EObject object, EClass eClass) {
		EObject root = EcoreUtil.getRootContainer(object);
		List<QvtdModelExtent> extents = new ArrayList<>(extentsByName.values());
		extents.addAll(sourceSnapshots.values());
		for (QvtdModelExtent extent : extents) {
			if (extent.getContents().contains(root)) {
				return indexOf(extent).instances(eClass);
			}
		}
		return List.of();
	}

	/**
	 * Lets source domains of the typed model match the given copy of its state before the run
	 * (§7.7, #353).
	 *
	 * @param typedModel the model that is source and target at once
	 * @param snapshot the copy of its contents
	 */
	public void snapshotForSources(TypedModel typedModel, QvtdModelExtent snapshot) {
		sourceSnapshots.put(typedModel.getName(), snapshot);
	}

	/** Drops the snapshots: what is matched from now on is the models as they are. */
	public void dropSnapshots() {
		sourceSnapshots.clear();
	}

	/**
	 * Switches between matching source domains (which read the snapshots) and anything else.
	 *
	 * @param sources {@code true} while source domains are matched
	 * @return the previous setting
	 */
	public boolean matchingSources(boolean sources) {
		boolean previous = matchingSources;
		matchingSources = sources;
		return previous;
	}

	/**
	 * The instances of a class in the extent of a typed model whose feature holds a given
	 * value — what a domain whose template says {@code { eModelElement = sc }} is looking for,
	 * with {@code sc} bound (#446).
	 *
	 * <p>The caller matches the whole template against each of them, as it does against every
	 * instance; this only spares it the ones that cannot match. Only a single-valued feature is
	 * indexed; for anything else the answer is every instance of the class.
	 *
	 * @param typedModel the model to search in
	 * @param eClass the type to match
	 * @param feature the feature whose value is known
	 * @param value the value it has to hold
	 * @return the instances to try, never {@code null}
	 */
	public List<EObject> instancesWith(TypedModel typedModel, EClass eClass,
			EStructuralFeature feature, Object value) {
		Objects.requireNonNull(eClass, "eClass must not be null");
		if (feature == null || feature.isMany()) {
			return allInstances(typedModel, eClass);
		}
		return indexOf(extentFor(typedModel)).instances(eClass, feature, value);
	}

	/**
	 * Adds an object to the extent of a typed model as a root, keeping the index of its
	 * instances current (#446).
	 *
	 * @param typedModel the model the object belongs to
	 * @param object the new root
	 */
	public void addRoot(TypedModel typedModel, EObject object) {
		QvtdModelExtent extent = getExtent(typedModel);
		extent.add(object);
		indexOf(extent).rootAdded(object);
	}

	/**
	 * Whether an object is a root of the extent of a typed model — the question
	 * {@code getContents().contains(object)} answers by reading every root (#446).
	 *
	 * @param typedModel the model
	 * @param object the object
	 * @return {@code true} if the object is a root of that model's extent
	 */
	public boolean isRoot(TypedModel typedModel, EObject object) {
		return indexOf(getExtent(typedModel)).isRoot(object);
	}

	/**
	 * Says that something changed in an extent that the index cannot have seen — a root removed
	 * from its contents, a blackbox operation that wrote to the model.
	 *
	 * @param extent the extent whose index is dropped
	 */
	public void invalidate(QvtdModelExtent extent) {
		ExtentIndex index = indexes.get(extent);
		if (index != null) {
			index.invalidate();
		}
	}

	/** Drops every index and the adapters that keep them current: the run is over. */
	public void close() {
		indexes.values().forEach(ExtentIndex::detach);
		indexes.clear();
	}

	private ExtentIndex indexOf(QvtdModelExtent extent) {
		return indexes.computeIfAbsent(extent, ExtentIndex::new);
	}

	/**
	 * The instances of each class of one extent, kept for as long as the run (#446).
	 *
	 * <p>A domain whose root is not bound yet asks for every instance of its type, once per
	 * binding of the other domains, and the find-or-create of an enforced domain asks the
	 * target — which grows while the relation runs. Reading the whole extent for each of those
	 * is a run that grows with the square of the model.
	 *
	 * <p>What a run does to a model, the index follows: an adapter on the roots adds what is
	 * created into a tree and drops the index where anything else changed — a removal, a
	 * containment written over — so the next question collects afresh. Roots come and go
	 * through this manager, which tells the index of them. The index lives for one run and the
	 * adapters go with it ({@link QvtrExtentManager#close()}).
	 */
	private static final class ExtentIndex {

		/** A class and one of its single-valued features: what a by-value index is kept for. */
		private record Indexed(EClass eClass, EStructuralFeature feature) { }

		private final QvtdModelExtent extent;
		private final Map<EClass, List<EObject>> byClass = new HashMap<>();
		private final Map<Indexed, Map<Object, List<EObject>>> byValue = new HashMap<>();
		private final Collection<EObject> roots =
				Collections.newSetFromMap(new IdentityHashMap<>());
		private final EContentAdapter watcher = new EContentAdapter() {
			@Override
			public void notifyChanged(Notification notification) {
				super.notifyChanged(notification);
				watched(notification);
				written(notification);
			}
		};

		ExtentIndex(QvtdModelExtent extent) {
			this.extent = extent;
			extent.getContents().forEach(this::watch);
		}

		List<EObject> instances(EClass eClass) {
			return Collections.unmodifiableList(
					byClass.computeIfAbsent(eClass, this::collect));
		}

		List<EObject> instances(EClass eClass, EStructuralFeature feature, Object value) {
			Map<Object, List<EObject>> buckets = byValue.computeIfAbsent(
					new Indexed(eClass, feature), this::group);
			return Collections.unmodifiableList(buckets.getOrDefault(value, List.of()));
		}

		boolean isRoot(EObject object) {
			return roots.contains(object);
		}

		void rootAdded(EObject root) {
			watch(root);
			index(root);
		}

		void invalidate() {
			// the roots are read afresh as well: one of them may be the thing that changed
			detach();
			extent.getContents().forEach(this::watch);
			forget();
		}

		private void forget() {
			byClass.clear();
			byValue.clear();
		}

		void detach() {
			roots.forEach(root -> root.eAdapters().remove(watcher));
			roots.clear();
		}

		private void watch(EObject root) {
			if (roots.add(root)) {
				root.eAdapters().add(watcher);
			}
		}

		/**
		 * What a change in a watched tree does to the index: an object added to a containment
		 * joins it, anything else that takes an object out of the model — a removal, a
		 * containment written over, a tree moved away — drops it.
		 */
		private void watched(Notification notification) {
			if (notification.isTouch()
					|| !(notification.getFeature() instanceof EReference reference)
					|| !reference.isContainment()) {
				return;
			}
			switch (notification.getEventType()) {
				case Notification.ADD -> index(notification.getNewValue());
				case Notification.ADD_MANY -> {
					if (notification.getNewValue() instanceof Collection<?> added) {
						added.forEach(this::index);
					}
				}
				case Notification.SET, Notification.UNSET -> {
					if (notification.getOldValue() == null) {
						index(notification.getNewValue());
					} else {
						forget();
					}
				}
				default -> forget();
			}
		}

		/**
		 * A value written where an object is indexed by that feature: the object changes
		 * bucket. Every other write says nothing about which objects the index holds.
		 */
		private void written(Notification notification) {
			if (notification.isTouch() || byValue.isEmpty()
					|| !(notification.getNotifier() instanceof EObject object)
					|| !(notification.getFeature() instanceof EStructuralFeature feature)
					|| feature.isMany()) {
				return;
			}
			for (Map.Entry<Indexed, Map<Object, List<EObject>>> entry : byValue.entrySet()) {
				Indexed indexed = entry.getKey();
				if (!feature.getName().equals(indexed.feature().getName())
						|| !indexed.eClass().isInstance(object)) {
					continue;
				}
				List<EObject> was = entry.getValue().get(notification.getOldValue());
				if (was != null) {
					was.remove(object);
				}
				entry.getValue().computeIfAbsent(object.eGet(indexed.feature()),
						v -> new ArrayList<>()).add(object);
			}
		}

		/** Adds an object and everything it holds to the lists of the classes they are of. */
		private void index(Object value) {
			if (!(value instanceof EObject object) || (byClass.isEmpty() && byValue.isEmpty())) {
				return;
			}
			for (Map.Entry<EClass, List<EObject>> entry : byClass.entrySet()) {
				if (entry.getKey().isInstance(object)) {
					entry.getValue().add(object);
				}
			}
			for (Map.Entry<Indexed, Map<Object, List<EObject>>> entry : byValue.entrySet()) {
				Indexed indexed = entry.getKey();
				if (indexed.eClass().isInstance(object)) {
					entry.getValue().computeIfAbsent(object.eGet(indexed.feature()),
							v -> new ArrayList<>()).add(object);
				}
			}
			object.eContents().forEach(this::index);
		}

		/** The instances of a class by the value of one of its single-valued features. */
		private Map<Object, List<EObject>> group(Indexed indexed) {
			Map<Object, List<EObject>> buckets = new HashMap<>();
			for (EObject object : byClass.computeIfAbsent(indexed.eClass(), this::collect)) {
				buckets.computeIfAbsent(object.eGet(indexed.feature()), v -> new ArrayList<>())
						.add(object);
			}
			return buckets;
		}

		private List<EObject> collect(EClass eClass) {
			List<EObject> found = new ArrayList<>();
			collectInstances(extent.getContents(), eClass, found);
			return found;
		}

		private void collectInstances(List<EObject> objects, EClass eClass, List<EObject> result) {
			for (EObject object : objects) {
				if (eClass.isInstance(object)) {
					result.add(object);
				}
				collectInstances(object.eContents(), eClass, result);
			}
		}
	}
}
