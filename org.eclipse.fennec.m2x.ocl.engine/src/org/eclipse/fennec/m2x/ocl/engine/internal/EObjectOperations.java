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
package org.eclipse.fennec.m2x.ocl.engine.internal;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;

/**
 * The reflective operations Ecore declares on {@code EObject} — {@code eClass},
 * {@code eContainer}, {@code eContents}, {@code eIsSet} and their siblings.
 *
 * <p>They are declared as {@code EOperation}s and carry no implementation EMF's reflective
 * {@code eInvoke} can reach: a generated class has no case for them in its invocation switch, and
 * a dynamic object answers "not a valid operation". The engine therefore calls the Java method of
 * the same name itself (#459).
 *
 * <p>{@code eInvoke} is not served: it is the mechanism this stands in for, and its argument is a
 * list of an {@code EOperation}'s arguments rather than a value an expression holds.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
final class EObjectOperations {

	/** The name of each operation with the number of arguments it takes. */
	private static final Map<String, Set<Integer>> ARITIES = Map.ofEntries(
			Map.entry("eClass", Set.of(0)),
			Map.entry("eIsProxy", Set.of(0)),
			Map.entry("eResource", Set.of(0)),
			Map.entry("eContainer", Set.of(0)),
			Map.entry("eContainingFeature", Set.of(0)),
			Map.entry("eContainmentFeature", Set.of(0)),
			Map.entry("eContents", Set.of(0)),
			Map.entry("eAllContents", Set.of(0)),
			Map.entry("eCrossReferences", Set.of(0)),
			Map.entry("eGet", Set.of(1, 2)),
			Map.entry("eSet", Set.of(2)),
			Map.entry("eIsSet", Set.of(1)),
			Map.entry("eUnset", Set.of(1)));

	private EObjectOperations() {
	}

	/** Whether this is one of them, called with as many arguments as it takes. */
	static boolean handles(String name, int argumentCount) {
		Set<Integer> arities = ARITIES.get(name);
		return arities != null && arities.contains(argumentCount);
	}

	/**
	 * Calls the operation on the object.
	 *
	 * @param name the operation name, one {@link #handles} answers for
	 * @param target the object to call it on
	 * @param args the arguments, as many as the operation takes
	 * @return its result, {@code null} where the operation has none
	 * @throws IllegalArgumentException as EMF raises it — a feature of another class, say
	 */
	static Object invoke(String name, EObject target, Object[] args) {
		switch (name) {
			case "eClass":
				return target.eClass();
			case "eIsProxy":
				return target.eIsProxy();
			case "eResource":
				return target.eResource();
			case "eContainer":
				return target.eContainer();
			case "eContainingFeature":
				return target.eContainingFeature();
			case "eContainmentFeature":
				return target.eContainmentFeature();
			case "eContents":
				// a copy: the expression holds a value, and the live list would let it change
				// the model through a read
				return new ArrayList<>(target.eContents());
			case "eAllContents":
				return allContents(target);
			case "eCrossReferences":
				return new ArrayList<>(target.eCrossReferences());
			case "eGet":
				return args.length == 1
						? target.eGet(feature(name, args[0]))
						: target.eGet(feature(name, args[0]), Boolean.TRUE.equals(args[1]));
			case "eSet":
				target.eSet(feature(name, args[0]), args[1]);
				return null;
			case "eIsSet":
				return target.eIsSet(feature(name, args[0]));
			case "eUnset":
				target.eUnset(feature(name, args[0]));
				return null;
			default:
				throw new IllegalArgumentException("not an operation of EObject: " + name);
		}
	}

	/** The contents of the whole tree below the object, as a list rather than an iterator. */
	private static List<Object> allContents(EObject target) {
		List<Object> contents = new ArrayList<>();
		for (Iterator<EObject> it = target.eAllContents(); it.hasNext();) {
			contents.add(it.next());
		}
		return contents;
	}

	/** The argument as the feature it has to be. */
	private static EStructuralFeature feature(String name, Object argument) {
		if (argument instanceof EStructuralFeature feature) {
			return feature;
		}
		throw new IllegalArgumentException("the argument of " + name + " is a feature, not "
				+ (argument == null ? "null" : argument.getClass().getSimpleName()));
	}
}
