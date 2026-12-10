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
package org.eclipse.fennec.m2x.ocl.parser.typing;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.fennec.m2x.model.ocl.CollectionItem;
import org.eclipse.fennec.m2x.model.ocl.CollectionLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.CollectionLiteralPart;
import org.eclipse.fennec.m2x.model.ocl.CollectionType;
import org.eclipse.fennec.m2x.model.ocl.OclExpression;
import org.eclipse.fennec.m2x.model.ocl.OperationCallExp;
import org.eclipse.fennec.m2x.model.ocl.StringLiteralExp;

/**
 * A comparison of two types that share no value (#452). The call is legal OCL — {@code =} and
 * {@code <>} are defined on {@code OclAny}, {@code includes} and its kin take an {@code OclAny} —
 * and its result is a constant: {@code =} is true of "instances of the same DataType [with] the
 * same value" and "false otherwise" (§11.3.1), so a filter written this way keeps nothing, or
 * everything, and the run succeeds. That is worth a warning, not an error.
 */
public final class OclDisjointComparison {

	/**
	 * What a call of this name does with its argument, and what it answers where no value is of
	 * both types.
	 *
	 * @param compares whether the two sides are compared, rather than one looked for in the other
	 * @param aCollection whether the argument is a collection of such values
	 * @param needsAnItem whether that collection has to hold one for the result to follow
	 * @param always the result the call then has
	 */
	private record Shape(boolean compares, boolean aCollection, boolean needsAnItem, String always) {}

	private static final Map<String, Shape> SHAPES = Map.of(
			"=", new Shape(true, false, false, "false"),
			"<>", new Shape(true, false, false, "true"),
			"includes", new Shape(false, false, false, "false"),
			"excludes", new Shape(false, false, false, "true"),
			"count", new Shape(false, false, false, "0"),
			// §11.7.3, §11.7.5: indexOf has self->includes(obj) for a precondition, so an
			// element the collection does not hold answers invalid
			"indexOf", new Shape(false, false, false, "invalid"),
			// §11.7.1: includesAll is c2->forAll(elem | self->includes(elem)), true of an empty
			// c2; excludesAll is the same with excludes, and true of an empty c2 either way
			"includesAll", new Shape(false, true, true, "false"),
			"excludesAll", new Shape(false, true, false, "true"));

	private OclDisjointComparison() {
	}

	/**
	 * The warning a call deserves where its two sides share no value.
	 *
	 * @param call the call, must not be {@code null}
	 * @return the message, or {@code null} where the call is none of these, a type is unknown,
	 *         or the two types have a value in common
	 */
	public static String messageFor(OperationCallExp call) {
		Objects.requireNonNull(call, "call must not be null");
		Shape shape = SHAPES.get(call.getName());
		if (shape == null || call.getOwnedSource() == null || call.getOwnedArguments().size() != 1) {
			return null;
		}
		OclExpression argument = call.getOwnedArguments().get(0);
		EClassifier left = shape.compares() ? call.getOwnedSource().getType()
				: elementType(call.getOwnedSource(), call.isIsArrow());
		EClassifier right = shape.aCollection()
				? elementTypeOfArgument(argument, shape.needsAnItem())
				: argument.getType();
		if (!OclTypeRules.shareNoValue(left, right)) {
			return null;
		}
		String what = shape.compares()
				? "'" + call.getName() + "' compares " + nameOf(left) + " with " + nameOf(right)
				: "'" + call.getName() + "' looks for a " + nameOf(right) + " in a collection of " + nameOf(left);
		return what + "; the two types share no value, the result is always " + shape.always() + "."
				+ hint(left, argument) + hint(right, call.getOwnedSource());
	}

	/**
	 * What the collection holds — the source itself where an arrow stands on a single value
	 * (§9.3.35 [B], the implicit {@code oclAsSet}), nothing where a single value is the receiver of an
	 * operation of its own, as {@code String::indexOf(String)} is.
	 */
	private static EClassifier elementType(OclExpression source, boolean isArrow) {
		EClassifier type = OclTypeRules.normalize(source.getType());
		if (type instanceof CollectionType collection) {
			return collection.getElementType();
		}
		return isArrow ? type : null;
	}

	/**
	 * What the argument collection holds. Where an item of it has to be found for the result to
	 * follow, only a literal of at least one item says that the collection has one: the empty
	 * collection is included by every collection.
	 */
	private static EClassifier elementTypeOfArgument(OclExpression argument, boolean needsAnItem) {
		if (!(OclTypeRules.normalize(argument.getType()) instanceof CollectionType collection)) {
			return null;
		}
		return !needsAnItem || hasAnItem(argument) ? collection.getElementType() : null;
	}

	/** Whether the expression is a collection literal with an item in it. */
	private static boolean hasAnItem(OclExpression argument) {
		if (!(argument instanceof CollectionLiteralExp literal)) {
			return false;
		}
		for (CollectionLiteralPart part : literal.getOwnedParts()) {
			if (part instanceof CollectionItem) {
				return true;
			}
		}
		return false;
	}

	/** The name of a type, a classifier of a metamodel qualified by its package. */
	private static String nameOf(EClassifier type) {
		EClassifier named = OclTypeRules.normalize(type);
		if ((named instanceof EClass || named instanceof EEnum) && named.getEPackage() != null
				&& named.getEPackage().getName() != null) {
			return named.getEPackage().getName() + "::" + named.getName();
		}
		return OclTypeRules.nameOf(named);
	}

	/** The literal the author meant, where the other side spells one of the enumeration's. */
	private static String hint(EClassifier type, OclExpression other) {
		if (!(OclTypeRules.normalize(type) instanceof EEnum enumeration)) {
			return "";
		}
		for (OclExpression text : texts(other)) {
			EEnumLiteral literal = text instanceof StringLiteralExp written && written.getStringSymbol() != null
					? enumeration.getEEnumLiteral(written.getStringSymbol())
					: null;
			if (literal != null) {
				return " Did you mean " + enumeration.getName() + "::" + literal.getName() + "?";
			}
		}
		return "";
	}

	/** The expressions a side writes: the items of a collection literal, or the side itself. */
	private static List<OclExpression> texts(OclExpression side) {
		if (!(side instanceof CollectionLiteralExp literal)) {
			return List.of(side);
		}
		List<OclExpression> items = new ArrayList<>();
		for (CollectionLiteralPart part : literal.getOwnedParts()) {
			if (part instanceof CollectionItem item && item.getOwnedItem() != null) {
				items.add(item.getOwnedItem());
			}
		}
		return items;
	}
}
