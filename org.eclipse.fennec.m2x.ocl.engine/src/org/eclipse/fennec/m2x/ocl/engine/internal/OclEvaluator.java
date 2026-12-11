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

import java.lang.reflect.InvocationTargetException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.eclipse.emf.common.util.BasicDiagnostic;
import org.eclipse.emf.common.util.BasicEList;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.ECollections;
import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.fennec.m2x.model.ocl.AnyType;
import org.eclipse.fennec.m2x.model.ocl.BooleanLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.CallExp;
import org.eclipse.fennec.m2x.model.ocl.CollectionItem;
import org.eclipse.fennec.m2x.model.ocl.CollectionKind;
import org.eclipse.fennec.m2x.model.ocl.CollectionLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.CollectionLiteralPart;
import org.eclipse.fennec.m2x.model.ocl.CollectionRange;
import org.eclipse.fennec.m2x.model.ocl.CollectionType;
import org.eclipse.fennec.m2x.model.ocl.EnumLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.IfExp;
import org.eclipse.fennec.m2x.model.ocl.IntegerLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.InvalidLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.InvalidType;
import org.eclipse.fennec.m2x.model.ocl.IterateExp;
import org.eclipse.fennec.m2x.model.ocl.IteratorExp;
import org.eclipse.fennec.m2x.model.ocl.LetExp;
import org.eclipse.fennec.m2x.model.ocl.MapLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.MapLiteralPart;
import org.eclipse.fennec.m2x.model.ocl.MessageExp;
import org.eclipse.fennec.m2x.model.ocl.NullLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.OclExpression;
import org.eclipse.fennec.m2x.model.ocl.OclType;
import org.eclipse.fennec.m2x.model.ocl.OperationCallExp;
import org.eclipse.fennec.m2x.model.ocl.PrimitiveType;
import org.eclipse.fennec.m2x.model.ocl.PropertyCallExp;
import org.eclipse.fennec.m2x.model.ocl.RealLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.StringLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.TupleLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.TupleLiteralPart;
import org.eclipse.fennec.m2x.model.ocl.TypeExp;
import org.eclipse.fennec.m2x.model.ocl.UnlimitedNaturalLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.Variable;
import org.eclipse.fennec.m2x.model.ocl.VariableExp;
import org.eclipse.fennec.m2x.model.ocl.VoidType;
import org.eclipse.fennec.m2x.model.ocl.util.OclSwitch;
import org.eclipse.fennec.m2x.ocl.api.OclContext;
import org.eclipse.fennec.m2x.ocl.api.OclControlFlowSignal;
import org.eclipse.fennec.m2x.ocl.api.OclEvaluationOptions;
import org.eclipse.fennec.m2x.ocl.api.OclEvaluationOptions.NullHandling;
import org.eclipse.fennec.m2x.ocl.api.OclFeatureValue;
import org.eclipse.fennec.m2x.ocl.api.OclInvalid;
import org.eclipse.fennec.m2x.ocl.api.OclOperation;
import org.eclipse.fennec.m2x.ocl.api.OclOperationException;
import org.eclipse.fennec.m2x.ocl.api.OclOperationProvider;
import org.eclipse.fennec.m2x.ocl.api.OclResult;
import org.eclipse.fennec.m2x.ocl.api.OclValues;

/**
 * Core OCL expression evaluator using the EMF-generated {@link OclSwitch}
 * for dispatch by AST node type.
 *
 * <p>Each {@code evaluate()} call creates a fresh evaluator instance with its own
 * {@link OclEvalEnvironment} — no shared mutable state, thread-safe by design.
 *
 * <p>The evaluator is a recursive interpreter: each {@code caseXxx} method evaluates
 * its child expressions recursively via {@link #eval(EObject)}.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
public class OclEvaluator extends OclSwitch<Object> {

	private static final String SOURCE_ID = "org.eclipse.fennec.m2x.ocl.engine";

	/**
	 * Internal sentinel for OCL null (OclVoid). The EMF-generated OclSwitch
	 * treats a Java {@code null} return from {@code caseXxx} as "not handled"
	 * and falls through to the next case. We use this sentinel to distinguish
	 * "OCL null" from "case not handled", and unwrap it in {@link #evaluate}.
	 */
	private static final Object OCL_NULL = new Object() {
		@Override
		public String toString() {
			return "OCL_NULL";
		}
	};

	private final OclEvaluationOptions options;
	private final List<OclOperationProvider> customProviders;
	private final PropertyAccessorCache accessorCache;
	private final List<Diagnostic> diagnostics = new ArrayList<>();

	/** Per let variable bound to {@code invalid}, the origin warnings held back for it (#461). */
	private final Map<Variable, List<String>> heldInvalidOrigins = new IdentityHashMap<>();

	private OclEvalEnvironment env;

	/**
	 * The expression node being evaluated, travelling with every diagnostic this evaluator
	 * reports. A message alone cannot be placed by anything downstream: M2T knows where each of
	 * its nodes came from, but only if it learns which node the problem was about (#116).
	 */
	private OclExpression currentNode;

	private PreStateSnapshot preStateSnapshot = PreStateSnapshot.EMPTY;
	private Map<DefRegistry.DefKey, DefRegistry.DefEntry> defProperties = Map.of();
	private Map<DefRegistry.DefKey, DefRegistry.DefEntry> deriveProperties = Map.of();
	private Map<DefRegistry.BodyKey, DefRegistry.DefEntry> documentBodies = Map.of();
	private int depth;

	/** Deadline for timeout enforcement (nanoseconds), or 0 if no timeout. */
	private long deadlineNanos;

	/** Set once the deadline was noticed, so a partial result cannot be answered as a value. */
	private boolean timedOut;

	/*
	 * 1-entry feature resolution cache ("last resolved").
	 *
	 * resolveFeature() maps (EClass, EStructuralFeature) → resolved feature.
	 * In iterator bodies (select, collect, forAll, ...) the same feature is
	 * accessed on many objects of the same EClass — hundreds or thousands of
	 * times. The 1-entry cache turns all but the first resolveFeature() call
	 * into a simple reference comparison (two == checks, ~1 ns), eliminating
	 * the getFeatureID() call (~5–10 ns) on every subsequent iteration.
	 *
	 * Thread-safety: OclEvaluator is per-evaluation (not shared), so plain
	 * fields are safe — no synchronization needed.
	 */
	private EClass lastResolvedClass;
	private EStructuralFeature lastResolvedInput;
	private EStructuralFeature lastResolvedOutput;

	/**
	 * Creates a new evaluator.
	 *
	 * @param env the root evaluation environment
	 * @param options evaluation options
	 * @param customProviders registered custom operation providers
	 * @param accessorCache the property accessor cache to use
	 */
	public OclEvaluator(OclEvalEnvironment env, OclEvaluationOptions options,
			List<OclOperationProvider> customProviders, PropertyAccessorCache accessorCache) {
		this.env = Objects.requireNonNull(env, "env must not be null");
		this.options = Objects.requireNonNull(options, "options must not be null");
		this.customProviders = Objects.requireNonNull(customProviders, "customProviders must not be null");
		this.accessorCache = Objects.requireNonNull(accessorCache, "accessorCache must not be null");
		if (options.timeout() != null) {
			deadlineNanos = System.nanoTime() + options.timeout().toNanos();
		}
	}

	/**
	 * Sets the pre-state snapshot for postcondition evaluation.
	 * Must be called before {@link #evaluate(OclExpression)}.
	 */
	public void setPreStateSnapshot(PreStateSnapshot snapshot) {
		this.preStateSnapshot = Objects.requireNonNull(snapshot, "snapshot must not be null");
	}

	/**
	 * Sets the def-property registry for Complete OCL {@code def:} expressions.
	 * Must be called before {@link #evaluate(OclExpression)}.
	 */
	public void setDefProperties(Map<DefRegistry.DefKey, DefRegistry.DefEntry> defProperties) {
		this.defProperties = Objects.requireNonNull(defProperties, "defProperties must not be null");
	}

	/**
	 * The {@code derive:} constraints of registered Complete OCL documents, by (classifier,
	 * feature name). Inside OCL evaluation a derivation wins over the stored value; EMF's own
	 * {@code eGet} stays untouched — that boundary belongs to the annotations (#204).
	 */
	public void setDeriveProperties(Map<DefRegistry.DefKey, DefRegistry.DefEntry> deriveProperties) {
		this.deriveProperties = Objects.requireNonNull(deriveProperties, "deriveProperties must not be null");
	}

	/**
	 * The {@code body:} constraints of registered Complete OCL documents, by (classifier,
	 * operation name). For OCL evaluation such a body answers the call — before EMF's
	 * {@code eInvoke}, which for a dynamic class has nothing to answer with; {@code eInvoke}
	 * itself stays the annotations' business (#204).
	 */
	public void setDocumentBodies(Map<DefRegistry.BodyKey, DefRegistry.DefEntry> documentBodies) {
		this.documentBodies = Objects.requireNonNull(documentBodies, "documentBodies must not be null");
	}

	/**
	 * Evaluates an expression and returns the result with diagnostics.
	 *
	 * @param expression the parsed OCL expression
	 * @return the evaluation result with diagnostics
	 */
	public OclResult evaluate(OclExpression expression) {
		Object result = eval(expression);
		// An evaluation that ran out of time has no result, whichever check noticed. Without
		// this, the answer depends on where the deadline was seen: between the iterations of a
		// closure it is invalid, inside the evaluation of the body it is whatever had been
		// collected until then — a truncated collection, with nothing about it saying so (#191).
		return new OclResult(timedOut ? OclInvalid.INSTANCE : result, diagnostics);
	}

	/**
	 * Internal evaluation entry point. Calls the EMF switch and unwraps
	 * the {@link #OCL_NULL} sentinel to Java {@code null}.
	 *
	 * <p>All recursive evaluation within {@code caseXxx} methods must use
	 * this method instead of {@code doSwitch} directly, so that OCL null
	 * values are correctly propagated through the expression tree.
	 */
	private Object eval(OclExpression expression) {
		if (expression == null) {
			return null; // null source (e.g. module-level QVT-O calls)
		}
		if (++depth > options.maxDepth()) {
			--depth;
			return addError("Maximum evaluation depth exceeded: " + options.maxDepth());
		}
		if (checkTimeout()) {
			--depth;
			return addError("Evaluation timeout exceeded");
		}
		OclExpression enclosing = currentNode;
		currentNode = expression;
		try {
			Object result = doSwitch(expression);
			return result == OCL_NULL ? null : result;
		} finally {
			currentNode = enclosing;
			--depth;
		}
	}

	/**
	 * Wraps a value for return from {@code caseXxx} methods: replaces
	 * Java {@code null} with {@link #OCL_NULL} so the EMF Switch does not
	 * treat it as "not handled".
	 */
	private static Object wrapNull(Object value) {
		return value == null ? OCL_NULL : value;
	}

	// --- Literal Expressions ---

	@Override
	public Object caseIntegerLiteralExp(IntegerLiteralExp exp) {
		return exp.getIntegerSymbol();
	}

	@Override
	public Object caseRealLiteralExp(RealLiteralExp exp) {
		// A Real is a BigDecimal (#322); the literal's double is read by its shortest decimal
		// spelling, which is the text the expression wrote for every literal of up to 15 digits
		return OclNumbers.real(BigDecimal.valueOf(exp.getRealSymbol()));
	}

	@Override
	public Object caseStringLiteralExp(StringLiteralExp exp) {
		return exp.getStringSymbol();
	}

	@Override
	public Object caseBooleanLiteralExp(BooleanLiteralExp exp) {
		return exp.isBooleanSymbol();
	}

	@Override
	public Object caseNullLiteralExp(NullLiteralExp exp) {
		return OCL_NULL;
	}

	@Override
	public Object caseInvalidLiteralExp(InvalidLiteralExp exp) {
		return OclInvalid.INSTANCE;
	}

	@Override
	public Object caseUnlimitedNaturalLiteralExp(UnlimitedNaturalLiteralExp exp) {
		long value = exp.getUnlimitedNaturalSymbol();
		if (value == -1L) {
			return OclUnlimitedNatural.INSTANCE;
		}
		return value;
	}

	@Override
	public Object caseEnumLiteralExp(EnumLiteralExp exp) {
		// The value a model holds for an enum attribute: the EEnumLiteral itself for a dynamic
		// package, the generated Java enum constant for a generated one — EEnumLiteral.getInstance()
		// is the canonical bridge and answers both. Returning the literal object instead made
		// `status = Status::DEPRECATED` false against every generated model (#133).
		EEnumLiteral literal = exp.getReferredLiteral();
		return literal == null ? null : literal.getInstance();
	}

	@Override
	public Object caseTypeExp(TypeExp exp) {
		return exp.getReferredType();
	}

	// --- Structural Expressions ---

	@Override
	public Object caseVariableExp(VariableExp exp) {
		Variable variable = exp.getReferredVariable();
		String name = variable.getName();
		if (env.contains(name)) {
			Object value = env.lookup(name);
			if (value == OclInvalid.INSTANCE && !absorbsInvalid(exp)) {
				releaseHeldInvalidOrigins(variable);
			}
			return wrapNull(value);
		}
		// §7.5.6 / §8.1.18: implicit self — bare name resolves to self.featureName
		if (env.contains("self")) {
			Object self = env.lookup("self");
			if (self instanceof EObject eObj) {
				EStructuralFeature sf = eObj.eClass().getEStructuralFeature(name);
				if (sf != null) {
					return wrapNull(eObj.eGet(sf));
				}
			}
		}
		return addError("Unresolved variable: " + name);
	}

	@Override
	public Object caseIfExp(IfExp exp) {
		Object condition = eval(exp.getOwnedCondition());
		if (condition == OclInvalid.INSTANCE) {
			return OclInvalid.INSTANCE;
		}
		if (!(condition instanceof Boolean)) {
			return addError("if-condition must be Boolean, got: "
					+ (condition == null ? "null" : condition.getClass().getSimpleName()));
		}
		return wrapNull((Boolean) condition
				? eval(exp.getOwnedThen())
				: eval(exp.getOwnedElse()));
	}

	@Override
	public Object caseLetExp(LetExp exp) {
		Variable variable = exp.getOwnedVariable();
		Object untyped = requireDeclaredType("let variable", variable);
		if (untyped != null) {
			return untyped;
		}
		Object value = null;
		int mark = diagnostics.size();
		if (variable.getOwnedInit() != null) {
			value = eval(variable.getOwnedInit());
		}
		List<String> enclosingHeld = value == OclInvalid.INSTANCE
				? heldInvalidOrigins.put(variable, withholdInvalidOrigins(mark))
				: heldInvalidOrigins.remove(variable);
		OclEvalEnvironment previousEnv = env;
		try {
			env = env.nested(variable.getName(), value);
			return wrapNull(eval(exp.getOwnedIn()));
		} finally {
			env = previousEnv;
			if (enclosingHeld == null) {
				heldInvalidOrigins.remove(variable);
			} else {
				heldInvalidOrigins.put(variable, enclosingHeld);
			}
		}
	}

	// --- Property Access ---

	@Override
	public Object casePropertyCallExp(PropertyCallExp exp) {
		EStructuralFeature sf = exp.getReferredProperty();
		if (sf == null) {
			return addError("Unresolved property on " + exp.eClass().getName());
		}

		Object source = eval(exp.getOwnedSource());

		// Safe navigation
		if (source == null && exp.isIsSafe()) {
			return OCL_NULL;
		}

		// Null/Invalid handling
		Object nullCheck = checkNullInvalid(source, "property '" + sf.getName() + "'", true);
		if (nullCheck != null) {
			return nullCheck;
		}

		// oclLocale: OclAny property (OCL v2.4 §11.2.1)
		if ("oclLocale".equals(sf.getName())) {
			Object localeValue = env.lookup("oclLocale");
			return localeValue == null ? OclEvalEnvironment.DEFAULT_OCL_LOCALE : localeValue;
		}

		// Tuple part access (tuples are represented as Map<String, Object>)
		if (source instanceof Map<?, ?> map) {
			Object value = map.get(sf.getName());
			return value == null ? OCL_NULL : value;
		}

		// Implicit collect: source is a collection, apply property to each element
		if (source instanceof Collection<?> col) {
			List<Object> result = new ArrayList<>(col.size());
			for (Object elem : col) {
				if (elem instanceof EObject elemObj) {
					Object intercepted = tryPropertyInterceptor(elemObj, sf.getName());
					if (intercepted != OclContext.PROPERTY_NOT_HANDLED) {
						result.add(intercepted == null ? OCL_NULL : widenInteger(intercepted));
					} else if (!deriveProperties.isEmpty()
							&& lookupDeriveProperty(elemObj.eClass(), sf.getName()) != null) {
						// A document's derive: wins over the stored value here too (#204)
						Object derivedResult = evaluateDefBody(
								lookupDeriveProperty(elemObj.eClass(), sf.getName()).body(), elemObj);
						result.add(derivedResult == null ? OCL_NULL : widenInteger(derivedResult));
					} else {
						// Check for def-property if real feature doesn't exist
						EStructuralFeature realFeat = elemObj.eClass().getEStructuralFeature(sf.getName());
						if (realFeat == null && !defProperties.isEmpty()) {
							DefRegistry.DefEntry defEntry = lookupDefProperty(elemObj.eClass(), sf.getName());
							if (defEntry != null && !defEntry.isOperation()) {
								Object defResult = evaluateDefBody(defEntry.body(), elemObj);
								result.add(defResult == null ? OCL_NULL : widenInteger(defResult));
								continue;
							}
						}
						EStructuralFeature actual = resolveFeature(elemObj, sf);
						if (elemObj.eClass().getFeatureID(actual) == -1) {
							return unknownProperty(elemObj, actual);
						}
						Object value = navigationValue(elemObj, actual, getProperty(elemObj, actual));
						result.add(value == null ? OCL_NULL : widenInteger(value));
					}
				} else {
					result.add(OclInvalid.INSTANCE);
				}
			}
			return result;
		}

		if (!(source instanceof EObject eo)) {
			return addError("Property access requires an EObject or Tuple, got: "
					+ (source == null ? "null" : source.getClass().getSimpleName()));
		}

		// @pre support: return captured pre-state value
		if (exp.isIsPre() && preStateSnapshot.hasPreValue(exp)) {
			return wrapNull(widenInteger(preStateSnapshot.getPreValue(exp)));
		}
		if (exp.isIsPre()) {
			Object preValue = preStateValue(eo, sf);
			if (preValue != NO_PRE_STATE) {
				return wrapNull(preValue);
			}
		}

		// Property interceptor (e.g., QVT-O intermediate properties)
		Object intercepted = tryPropertyInterceptor(eo, sf.getName());
		if (intercepted != OclContext.PROPERTY_NOT_HANDLED) {
			return intercepted == null ? OCL_NULL : widenInteger(intercepted);
		}

		// A document's derive: wins over the stored value — inside OCL evaluation only (#204)
		if (!deriveProperties.isEmpty()) {
			DefRegistry.DefEntry derived = lookupDeriveProperty(eo.eClass(), sf.getName());
			if (derived != null) {
				Object derivedResult = evaluateDefBody(derived.body(), eo);
				return derivedResult == null ? OCL_NULL : widenInteger(derivedResult);
			}
		}

		// Check if the feature actually exists on the runtime EClass
		// Real features have priority over def-properties
		EStructuralFeature realFeature = eo.eClass().getEStructuralFeature(sf.getName());
		if (realFeature != null) {
			sf = resolveFeature(eo, sf);
			Object value = navigationValue(eo, sf, getProperty(eo, sf));
			return value == null ? OCL_NULL : widenInteger(value);
		}

		// Def-property evaluation (Complete OCL def: constraints)
		if (!defProperties.isEmpty()) {
			DefRegistry.DefEntry defEntry = lookupDefProperty(eo.eClass(), sf.getName());
			if (defEntry != null && !defEntry.isOperation()) {
				Object defResult = evaluateDefBody(defEntry.body(), eo);
				return defResult == null ? OCL_NULL : widenInteger(defResult);
			}
		}

		// Fallback: try resolveFeature (may work for cross-type features)
		sf = resolveFeature(eo, sf);
		if (eo.eClass().getFeatureID(sf) == -1) {
			return unknownProperty(eo, sf);
		}
		Object value = navigationValue(eo, sf, getProperty(eo, sf));
		return value == null ? OCL_NULL : widenInteger(value);
	}

	/**
	 * The OCL value of a many-valued feature: a Set, OrderedSet, Bag or Sequence according to the
	 * feature's {@code unique} and {@code ordered} flags (OCL v2.4 §7.5.3, §7.5.11) — the kind the
	 * parser already gives the navigation. EMF's own list classified as a Sequence, so
	 * {@code self.employees->including(self.employees->first())} grew an OrderedSet (#319).
	 *
	 * <p>A copy, not a view: it keeps an expression from writing into the model through a
	 * collection operation and from seeing a later change of the model, which matters for a
	 * value captured as {@code @pre}. The order of the model's list is kept, and the copy
	 * remembers owner and feature ({@link OclFeatureValue}) for the #182 guard and for QVT-O.
	 */
	private static Object navigationValue(EObject owner, EStructuralFeature feature, Object value) {
		if (!feature.isMany() || !(value instanceof Collection<?> list)) {
			return value;
		}
		return FeatureValues.of(owner, feature, list);
	}

	// --- Operation Call ---

	@Override
	public Object caseOperationCallExp(OperationCallExp exp) {
		Object source = eval(exp.getOwnedSource());
		String opName = exp.getName();

		// Implicit self: when source expression is null (bare operation call like toUpper()),
		// resolve 'self' from the environment — supports post expressions in M2T templates
		// and other contexts where self is a non-EObject value (e.g., String).
		if (source == null && exp.getOwnedSource() == null && env.contains("self")) {
			source = env.lookup("self");
		}

		// @pre support: return captured pre-state value
		if (exp.isIsPre() && preStateSnapshot.hasPreValue(exp)) {
			return wrapNull(preStateSnapshot.getPreValue(exp));
		}

		// oclIsInState (§11.3.1) needs UML state machines, which Ecore models do not have. Say so
		// before the argument — a state name — is evaluated as an unknown variable (#321)
		if ("oclIsInState".equals(opName)) {
			return addError("oclIsInState is not supported: Ecore models have no state machines");
		}

		// oclIsNew(): check if object existed before the operation
		if ("oclIsNew".equals(opName)) {
			// §11.3.2 OclVoid: "oclIsNew() : Boolean — Evaluates to false." (#321)
			if (source == null) {
				return false;
			}
			// A.3.2.2: oclIsNew may only be used in a postcondition. Without a pre-state every
			// object counted as new — an answer, but a made-up one (#323)
			if (preStateSnapshot == PreStateSnapshot.EMPTY) {
				return addError("oclIsNew() needs the pre-state of an operation; it is defined in"
						+ " postconditions only (OCL v2.4 §7.5.9)");
			}
			return source instanceof EObject eo ? !preStateSnapshot.existedBefore(eo) : OclInvalid.INSTANCE;
		}

		// Safe navigation
		if (source == null && exp.isIsSafe()) {
			return OCL_NULL;
		}

		// Spec §9.3.35[B]: Arrow on non-collection → implicit oclAsSet()
		// §11.3.2: null.oclAsSet() = Set{}, §11.3.3: invalid.oclAsSet() = invalid
		// §11.3.1: value.oclAsSet() = Set{value}
		// Must be applied BEFORE null-safe operations so null->oclIsUndefined() works correctly
		if (isArrowCall(exp) && !(source instanceof Collection<?>) && !(source instanceof Map<?, ?>)) {
			if (source == null) {
				source = new OclSet<>();
			} else if (source == OclInvalid.INSTANCE) {
				// invalid.oclAsSet() = invalid → propagates through all operations
				// (but oclIsUndefined/oclIsInvalid are exception ops, handled below)
			} else {
				OclSet<Object> wrapped = new OclSet<>();
				wrapped.add(source);
				source = wrapped;
			}
		}

		// allInstances() — Type.allInstances() returns Set of all instances. Whether the source is
		// a type is decided by the expression, not by the value: since #156 a type literal
		// evaluates to the EClass itself, and an EClass is also an EObject a model may contain.
		if ("allInstances".equals(opName) && exp.getOwnedSource() instanceof TypeExp) {
			return wrapNull(evaluateAllInstances(source));
		}

		// OclAny null/invalid-safe operations (must work on null/invalid source)
		if (isNullSafeOperation(opName)) {
			Object[] args = evaluateArguments(exp.getOwnedArguments());
			return wrapNull(reportArgumentError(OclStdlib.dispatch(opName, source, args, options, resolveOclLocale())));
		}

		// Three-valued boolean logic (OCL v2.4 §11.3.1)
		// Must be handled before generic null/invalid checks to support short-circuit
		if (isBooleanThreeValuedOp(opName)
				&& (source instanceof Boolean || source == OclInvalid.INSTANCE || source == null)) {
			Object[] args = evaluateArguments(exp.getOwnedArguments());
			return wrapNull(evaluateThreeValuedBoolean(opName, source, args));
		}

		// Null/Invalid handling for other operations
		Object nullCheck = checkNullInvalid(source, "operation '" + opName + "'");
		if (nullCheck != null) {
			return nullCheck;
		}

		// Evaluate arguments
		Object[] args = evaluateArguments(exp.getOwnedArguments());

		// Check for OclInvalid in arguments — propagate invalid
		for (Object arg : args) {
			if (arg == OclInvalid.INSTANCE) {
				return OclInvalid.INSTANCE;
			}
		}

		// A null argument of a non-collection standard-library operation has no reading: 'a' + null
		// and 1 + null are invalid (OCL v2.4 §11.2.3), reported below (#270). An operation the
		// model, a document or the host language defines takes it: null conforms to every type
		// (§8.2, §11.2.1), and its body decides (QVT v1.3 §8.2.1.10, #306).
		boolean nullArgument = false;
		if (!(source instanceof Collection<?>) && !(source instanceof Map<?, ?>)) {
			for (Object arg : args) {
				nullArgument |= arg == null;
			}
		}

		// A document's body: answers the call for OCL evaluation (#204) — checked before
		// eInvoke, which for a dynamic class has no implementation to offer
		if (!documentBodies.isEmpty() && source instanceof EObject bodyTarget) {
			EOperation called = exp.getReferredOperation() != null ? exp.getReferredOperation()
					: findOperation(bodyTarget.eClass(), opName, args);
			DefRegistry.DefEntry bodyEntry = called == null ? null
					: lookupBody(bodyTarget.eClass(), called);
			if (bodyEntry != null && bodyEntry.parameterNames().size() == args.length) {
				Map<String, Object> arguments = new LinkedHashMap<>();
				for (int i = 0; i < args.length; i++) {
					arguments.put(bodyEntry.parameterNames().get(i), args[i]);
				}
				OclEvalEnvironment previousEnv = env;
				env = OclEvalEnvironment.root(OclContext.of(bodyTarget, arguments));
				try {
					return wrapNull(widenInteger(eval(bodyEntry.body())));
				} finally {
					env = previousEnv;
				}
			}
		}

		// Ecore's reflective operations on EObject — eClass, eContainer, eIsSet and the rest.
		// They are EOperations without an implementation eInvoke can reach, so the engine calls
		// the Java method itself; a class that declares an operation of that name keeps it (#459)
		if (source instanceof EObject reflectiveTarget
				&& EObjectOperations.handles(opName, args.length)
				&& findOperation(reflectiveTarget.eClass(), opName, args) == null) {
			try {
				return wrapNull(EObjectOperations.invoke(opName, reflectiveTarget, args));
			} catch (RuntimeException e) {
				if (e instanceof OclControlFlowSignal) {
					throw e;
				}
				return addError("Operation invocation failed: " + opName + " - " + e.getMessage());
			}
		}

		// 1. Try Ecore model operation: the one the parser resolved, or — where the parser did
		// not know the source's type, as for a QVT-O property of type EPackage — the object's
		// own operation of that name and arity (OCL v2.4 §7.5.4, #300)
		EOperation operation = exp.getReferredOperation();
		boolean foundByName = false;
		if (operation == null && source instanceof EObject eo) {
			operation = findOperation(eo.eClass(), opName, args);
			foundByName = operation != null;
		}
		if (operation != null && source instanceof EObject eo) {
			try {
				return wrapNull(eo.eInvoke(operation, invocationArguments(operation, args)));
			} catch (InvocationTargetException e) {
				Throwable cause = e.getCause();
				return addError("Operation invocation failed: " + opName + " - " + (cause != null ? cause.getMessage() : e.getMessage()));
			} catch (NullPointerException | ClassCastException e) {
				// Generated eInvoke code casts and unboxes its arguments without a check: a null
				// for an int parameter, say. An error of the call, not of the evaluation (#306)
				return addError("Operation invocation failed: " + opName + " - " + e);
			} catch (UnsupportedOperationException e) {
				// No generated eInvoke switch and no delegate that answers for this
				// operation. Letting EMF's exception escape would tear down an evaluation
				// that has a diagnostics channel for exactly this.
				if (!foundByName) {
					return addError("Operation '" + opName + "' has no implementation."
							+ " Either the model is generated and implements it, or the"
							+ " operation carries an OCL body annotation and the package"
							+ " declares the delegate (see installDelegates())");
				}
				// Matched by name only: the standard library or a provider may still answer
			} catch (RuntimeException e) {
				// What a model's own eInvoke raises is an error of the call, and belongs in the
				// diagnostics rather than out of evaluate() — EMF answers an unknown operation
				// of a dynamic object with IllegalArgumentException (#459)
				if (e instanceof OclControlFlowSignal) {
					throw e;
				}
				return addError("Operation invocation failed: " + opName + " - " + e);
			}
		}

		if (nullArgument) {
			// Not the standard library's to answer: a user-defined operation, or the error of #270.
			// Reported, not only answered — a generator otherwise wrote the word OclInvalid into
			// its document while the run counted as successful.
			Object custom = dispatchCustomOperation(opName, source, args);
			if (custom != OclStdlib.NOT_FOUND) {
				return wrapNull(custom);
			}
			return addError("Null argument for operation '" + opName + "'");
		}

		// 2. Try standard library
		Object result = OclStdlib.dispatch(opName, source, args, options, resolveOclLocale());
		if (result instanceof OclStdlib.ArgumentError) {
			return reportArgumentError(result);
		}
		if (result != OclStdlib.NOT_FOUND) {
			reportInvalidOrigin(exp, result, source, args);
			return wrapNull(result);
		}

		// 3. Try custom operation providers
		result = dispatchCustomOperation(opName, source, args);
		if (result != OclStdlib.NOT_FOUND) {
			return wrapNull(result);
		}

		if (source == null && exp.getOwnedSource() != null) {
			// A receiver that evaluated to null: the call is invalid, whatever the operation is
			// (OCL v2.4 §11.2.3). The name is not what went wrong, so it is not reported as an
			// unknown operation — a call with no receiver at all, a helper the document does not
			// define, still is (#457)
			reportInvalidOrigin(exp, OclInvalid.INSTANCE, source, args);
			return OclInvalid.INSTANCE;
		}
		return addError("Unknown operation: " + opName + " on "
				+ (source == null ? "null" : source.getClass().getSimpleName()));
	}

	// --- Collection Literals ---

	@Override
	public Object caseCollectionLiteralExp(CollectionLiteralExp exp) {
		CollectionKind kind = exp.getKind();
		List<Object> elements = new ArrayList<>();

		for (CollectionLiteralPart part : exp.getOwnedParts()) {
			if (part instanceof CollectionItem item) {
				Object value = eval(item.getOwnedItem());
				// §11.7.1 [1]: "A collection cannot contain invalid values" — the literal is invalid
				// (§7.4.13: an expression with an invalid part is invalid itself, #316)
				if (value == OclInvalid.INSTANCE) {
					return OclInvalid.INSTANCE;
				}
				elements.add(value);
			} else if (part instanceof CollectionRange range) {
				Object first = eval(range.getOwnedFirst());
				Object last = eval(range.getOwnedLast());
				if (!(first instanceof Long f) || !(last instanceof Long l)) {
					// Eclipse bug415661: invalid/null bounds → silently return invalid
					if (first == OclInvalid.INSTANCE || last == OclInvalid.INSTANCE
							|| first == null || last == null) {
						return OclInvalid.INSTANCE;
					}
					return addError("Collection range requires Integer bounds");
				}
				// §8.3.7 CollectionRange [2] IncreasingRange: first <= last. A decreasing range has
				// no defined value; it is empty with a WARNING, the way Eclipse and every
				// Sequence{1..n} with n = 0 read it, and invalid under specStrict (#326)
				if (f > l) {
					if (options.specStrict()) {
						return addError("Collection range " + f + ".." + l
								+ " is decreasing (OCL v2.4 §8.3.7 CollectionRange [2])");
					}
					addWarning("Collection range " + f + ".." + l + " is decreasing — evaluated as empty");
					continue;
				}
				long rangeSize = l - f + 1;
				if (rangeSize > options.maxCollectionSize()) {
					return addError("Collection range size " + rangeSize
							+ " exceeds maximum allowed size: " + options.maxCollectionSize());
				}
				for (long i = f; i <= l; i++) {
					elements.add(i);
				}
			}
			if (elements.size() > options.maxCollectionSize()) {
				return addError("Collection size " + elements.size()
						+ " exceeds maximum allowed size: " + options.maxCollectionSize());
			}
		}

		return switch (kind) {
			case SET -> new OclSet<>(elements);
			case ORDERED_SET -> new OclOrderedSet<>(elements);
			case SEQUENCE -> new ArrayList<>(elements);
			case BAG -> new OclBag<>(elements);
			case COLLECTION -> new ArrayList<>(elements);
		};
	}

	// --- Tuple Literals ---

	@Override
	public Object caseTupleLiteralExp(TupleLiteralExp exp) {
		Map<String, Object> tuple = new LinkedHashMap<>();
		for (TupleLiteralPart part : exp.getOwnedParts()) {
			Object value = null;
			if (part.getOwnedInit() != null) {
				value = eval(part.getOwnedInit());
			}
			// An expression with an invalid part is invalid itself (§7.4.13), as a collection
			// literal is since #316; null stays a legal part value (#448)
			if (value == OclInvalid.INSTANCE) {
				return OclInvalid.INSTANCE;
			}
			tuple.put(part.getName(), value);
		}
		return tuple;
	}

	// --- Map Literals (v2.5) ---

	@Override
	public Object caseMapLiteralExp(MapLiteralExp exp) {
		Map<Object, Object> map = new LinkedHashMap<>();
		for (MapLiteralPart part : exp.getOwnedParts()) {
			Object key = eval(part.getOwnedKey());
			Object value = eval(part.getOwnedValue());
			map.put(key, value);
		}
		return map;
	}

	// --- Iterator Expressions (OCL v2.4 Section 11.9) ---

	@Override
	public Object caseIteratorExp(IteratorExp exp) {
		Object source = eval(exp.getOwnedSource());

		if (source == null && exp.isIsSafe()) {
			return OCL_NULL;
		}
		// Spec §9.3.35[B]: Arrow on non-collection → implicit oclAsSet()
		if (isArrowCall(exp) && !(source instanceof Collection<?>) && !(source instanceof Map<?, ?>)) {
			if (source == null) {
				source = new OclSet<>();
			} else if (source == OclInvalid.INSTANCE) {
				// invalid.oclAsSet() = invalid → propagates
			} else {
				OclSet<Object> wrapped = new OclSet<>();
				wrapped.add(source);
				source = wrapped;
			}
		}
		Object nullCheck = checkNullInvalid(source, "iterator '" + exp.getName() + "'");
		if (nullCheck != null) {
			return nullCheck;
		}
		if (!(source instanceof Collection<?> coll)) {
			return addError("Iterator source must be a Collection, got: "
					+ (source == null ? "null" : source.getClass().getSimpleName()));
		}

		List<Variable> iterVars = exp.getOwnedIterators();
		String iterName = exp.getName();

		return wrapNull(switch (iterName) {
			case "select" -> iteratorSelect(coll, iterVars, exp.getOwnedBody());
			case "reject" -> iteratorReject(coll, iterVars, exp.getOwnedBody());
			case "collect" -> iteratorCollect(coll, iterVars, exp.getOwnedBody());
			case "collectNested" -> iteratorCollectNested(coll, iterVars, exp.getOwnedBody());
			case "forAll" -> iteratorForAll(coll, iterVars, exp.getOwnedBody());
			case "exists" -> iteratorExists(coll, iterVars, exp.getOwnedBody());
			case "any" -> iteratorAny(coll, iterVars, exp.getOwnedBody());
			case "one" -> iteratorOne(coll, iterVars, exp.getOwnedBody());
			case "isUnique" -> iteratorIsUnique(coll, iterVars, exp.getOwnedBody());
			case "sortedBy" -> iteratorSortedBy(coll, iterVars, exp.getOwnedBody());
			case "closure" -> iteratorClosure(coll, iterVars, exp.getOwnedBody());
			default -> addError("Unknown iterator: " + iterName);
		});
	}

	@Override
	public Object caseIterateExp(IterateExp exp) {
		Object source = eval(exp.getOwnedSource());

		if (source == null && exp.isIsSafe()) {
			return OCL_NULL;
		}
		// Spec §9.3.35[B]: Arrow on non-collection → implicit oclAsSet()
		if (isArrowCall(exp) && !(source instanceof Collection<?>) && !(source instanceof Map<?, ?>)) {
			if (source == null) {
				source = new OclSet<>();
			} else if (source == OclInvalid.INSTANCE) {
				// invalid.oclAsSet() = invalid → propagates
			} else {
				OclSet<Object> wrapped = new OclSet<>();
				wrapped.add(source);
				source = wrapped;
			}
		}
		Object nullCheck = checkNullInvalid(source, "iterate");
		if (nullCheck != null) {
			return nullCheck;
		}
		if (!(source instanceof Collection<?> coll)) {
			return addError("Iterate source must be a Collection, got: "
					+ (source == null ? "null" : source.getClass().getSimpleName()));
		}

		Variable accVar = exp.getOwnedResult();
		Object untyped = requireDeclaredType("accumulator", accVar);
		if (untyped != null) {
			return untyped;
		}
		Object accValue = accVar.getOwnedInit() != null ? eval(accVar.getOwnedInit()) : null;
		List<Variable> iterVars = exp.getOwnedIterators();

		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : coll) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				env = env.nested(accVar.getName(), accValue);
				accValue = eval(exp.getOwnedBody());
				if (accValue == OclInvalid.INSTANCE) {
					return OclInvalid.INSTANCE;
				}
			}
			return wrapNull(accValue);
		} finally {
			env = previousEnv;
		}
	}

	// --- Iterator implementations ---

	/**
	 * Checks the body of an iterator whose body is a condition (OCL v2.4 §8.3.7 IteratorExp [3]:
	 * select, reject, forAll, exists, any, one). Boolean, null and invalid pass; anything else is
	 * reported and becomes invalid instead of being read silently as false or null (#315).
	 */
	private Object booleanBody(String iterator, Object bodyResult) {
		if (bodyResult == null || bodyResult instanceof Boolean || bodyResult == OclInvalid.INSTANCE) {
			return bodyResult;
		}
		return addError("Body of '" + iterator + "' must be Boolean, got: "
				+ bodyResult.getClass().getSimpleName());
	}

	private Object iteratorSelect(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		List<Object> result = new ArrayList<>();
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object bodyResult = booleanBody("select", eval(body));
				if (bodyResult == OclInvalid.INSTANCE || bodyResult == null) {
					return OclInvalid.INSTANCE;
				}
				if (Boolean.TRUE.equals(bodyResult)) {
					result.add(element);
				}
			}
			return preserveKind(source, result);
		} finally {
			env = previousEnv;
		}
	}

	private Object iteratorReject(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		List<Object> result = new ArrayList<>();
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object bodyResult = booleanBody("reject", eval(body));
				if (bodyResult == OclInvalid.INSTANCE || bodyResult == null) {
					return OclInvalid.INSTANCE;
				}
				if (!Boolean.TRUE.equals(bodyResult)) {
					result.add(element);
				}
			}
			return preserveKind(source, result);
		} finally {
			env = previousEnv;
		}
	}

	private Object iteratorCollect(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		// Set/Bag source → Bag result; Sequence/OrderedSet source → Sequence result
		boolean isBagResult = source instanceof Set<?> || source instanceof OclBag<?>;
		List<Object> result = isBagResult ? new OclBag<>() : new ArrayList<>();
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object bodyResult = eval(body);
				// §11.9.2: collectNested = iterate(… result->including(body)), and including(invalid)
				// is invalid — a collection never holds invalid (§11.7.1 [1], #316)
				if (bodyResult == OclInvalid.INSTANCE) {
					return OclInvalid.INSTANCE;
				}
				// §11.9.1: collect = collectNested(…)->flatten(), and flatten is recursive (#316)
				if (bodyResult instanceof Collection<?> nested) {
					OclStdlib.flattenInto(nested, result);
				} else {
					result.add(bodyResult);
				}
				// Checked while collecting, not after: with a collection-valued body the result
				// is source × body, which is the square of the limit before an after-check runs
				if (result.size() > options.maxCollectionSize()) {
					return addError("collect result size exceeds maximum allowed size: "
							+ options.maxCollectionSize());
				}
			}
			return result;
		} finally {
			env = previousEnv;
		}
	}

	private Object iteratorCollectNested(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		// §11.9.2/§11.9.3: Set/Bag → Bag; §11.9.4/§11.9.5: Sequence/OrderedSet → Sequence
		boolean isBagResult = source instanceof Set<?> || source instanceof OclBag<?>;
		List<Object> result = isBagResult ? new OclBag<>() : new ArrayList<>();
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object bodyResult = eval(body);
				if (bodyResult == OclInvalid.INSTANCE) {
					return OclInvalid.INSTANCE; // including(invalid) is invalid (#316)
				}
				result.add(bodyResult);
			}
			return result; // collectNested does NOT flatten
		} finally {
			env = previousEnv;
		}
	}

	private Object iteratorForAll(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		if (iterVars.size() > 1) {
			return iteratorForAllMulti(source, iterVars, body, 0);
		}
		// Spec §11.9.1: false > invalid > null > true
		boolean hasInvalid = false;
		boolean hasNull = false;
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object bodyResult = booleanBody("forAll", eval(body));
				if (Boolean.FALSE.equals(bodyResult)) {
					return false;
				}
				if (bodyResult == OclInvalid.INSTANCE) {
					hasInvalid = true;
				} else if (!Boolean.TRUE.equals(bodyResult)) {
					hasNull = true;
				}
			}
			return hasInvalid ? OclInvalid.INSTANCE : hasNull ? null : true;
		} finally {
			env = previousEnv;
		}
	}

	private Object iteratorForAllMulti(Collection<?> source, List<Variable> iterVars,
			OclExpression body, int depth) {
		// Spec §11.9.1: false > invalid > null > true
		boolean hasInvalid = false;
		boolean hasNull = false;
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(depth).getName(), element);
				Object result;
				if (depth + 1 < iterVars.size()) {
					result = iteratorForAllMulti(source, iterVars, body, depth + 1);
				} else {
					result = booleanBody("forAll", eval(body));
				}
				if (Boolean.FALSE.equals(result)) {
					return false;
				}
				if (result == OclInvalid.INSTANCE) {
					hasInvalid = true;
				} else if (!Boolean.TRUE.equals(result)) {
					hasNull = true;
				}
			}
			return hasInvalid ? OclInvalid.INSTANCE : hasNull ? null : true;
		} finally {
			env = previousEnv;
		}
	}

	private Object iteratorExists(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		if (iterVars.size() > 1) {
			return iteratorExistsMulti(source, iterVars, body, 0);
		}
		// Spec §11.9.1: true > invalid > null > false
		boolean hasInvalid = false;
		boolean hasNull = false;
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object bodyResult = booleanBody("exists", eval(body));
				if (Boolean.TRUE.equals(bodyResult)) {
					return true;
				}
				if (bodyResult == OclInvalid.INSTANCE) {
					hasInvalid = true;
				} else if (!Boolean.FALSE.equals(bodyResult)) {
					hasNull = true;
				}
			}
			return hasInvalid ? OclInvalid.INSTANCE : hasNull ? null : false;
		} finally {
			env = previousEnv;
		}
	}

	private Object iteratorExistsMulti(Collection<?> source, List<Variable> iterVars,
			OclExpression body, int depth) {
		// Spec §11.9.1: true > invalid > null > false
		boolean hasInvalid = false;
		boolean hasNull = false;
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(depth).getName(), element);
				Object result;
				if (depth + 1 < iterVars.size()) {
					result = iteratorExistsMulti(source, iterVars, body, depth + 1);
				} else {
					result = booleanBody("exists", eval(body));
				}
				if (Boolean.TRUE.equals(result)) {
					return true;
				}
				if (result == OclInvalid.INSTANCE) {
					hasInvalid = true;
				} else if (!Boolean.FALSE.equals(result)) {
					hasNull = true;
				}
			}
			return hasInvalid ? OclInvalid.INSTANCE : hasNull ? null : false;
		} finally {
			env = previousEnv;
		}
	}

	/**
	 * {@code any} (OCL v2.4 §11.9.1): "Returns invalid if any body evaluates to invalid for any
	 * element, otherwise if there are one or more elements for which body is true, an
	 * indeterminate choice of one of them is returned, otherwise the result is invalid."
	 *
	 * <p>A null or invalid body is invalid — the mapping is {@code select(…)->asSequence()->first()},
	 * and {@code select} is invalid for both. Without a match the result is {@code null} by
	 * default, which is what Eclipse OCL answers (OMG issue 18504), and {@code invalid} under
	 * {@link OclEvaluationOptions#specStrict()} (#316). Strict, every body is evaluated before a
	 * match is returned, so an invalid body after the match is not missed.
	 */
	private Object iteratorAny(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		boolean strict = options.specStrict();
		boolean found = false;
		Object match = null;
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object bodyResult = booleanBody("any", eval(body));
				if (bodyResult == OclInvalid.INSTANCE || bodyResult == null) {
					return OclInvalid.INSTANCE;
				}
				if (Boolean.TRUE.equals(bodyResult) && !found) {
					if (!strict) {
						return element;
					}
					found = true;
					match = element;
				}
			}
			if (found) {
				return match;
			}
			return strict ? OclInvalid.INSTANCE : null;
		} finally {
			env = previousEnv;
		}
	}

	/**
	 * {@code one} (OCL v2.4 §11.9.1): "Results in invalid if there is any element for which body is
	 * invalid, otherwise true if there is exactly one element for which body is true."
	 * By default it stops at the second match, like Eclipse OCL; under
	 * {@link OclEvaluationOptions#specStrict()} every body is evaluated first (#316).
	 */
	private Object iteratorOne(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		boolean strict = options.specStrict();
		int matches = 0;
		boolean hasInvalid = false;
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object bodyResult = booleanBody("one", eval(body));
				if (Boolean.TRUE.equals(bodyResult)) {
					if (++matches > 1 && !strict) {
						return false; // more than one
					}
				} else if (!Boolean.FALSE.equals(bodyResult)) {
					hasInvalid = true; // invalid/null body
				}
			}
			if (hasInvalid) {
				return OclInvalid.INSTANCE;
			}
			return matches == 1;
		} finally {
			env = previousEnv;
		}
	}

	/**
	 * {@code isUnique} (OCL v2.4 §11.9.1): "Results in invalid if body evaluates to invalid for any
	 * element in the source collection, otherwise true if body evaluates to a different, possibly
	 * null, value for each element." Different means OCL {@code <>}, so {@code 1} and {@code 1.0}
	 * are the same value (#317). By default the first duplicate ends the iteration, like Eclipse
	 * OCL; under {@link OclEvaluationOptions#specStrict()} every body is evaluated first (#316).
	 */
	private Object iteratorIsUnique(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		boolean strict = options.specStrict();
		boolean duplicate = false;
		Set<Object> seen = new OclSet<>();
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : source) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object bodyResult = eval(body);
				if (bodyResult == OclInvalid.INSTANCE) {
					return OclInvalid.INSTANCE;
				}
				if (!seen.add(bodyResult)) {
					if (!strict) {
						return false;
					}
					duplicate = true;
				}
			}
			return !duplicate;
		} finally {
			env = previousEnv;
		}
	}

	private Object iteratorSortedBy(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		List<Object> elements = new ArrayList<>(source);
		// Pre-compute sort keys and check for invalid
		List<Object> keys = new ArrayList<>(elements.size());
		OclEvalEnvironment previousEnv = env;
		try {
			for (Object element : elements) {
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object key = eval(body);
				if (key == OclInvalid.INSTANCE) {
					return OclInvalid.INSTANCE;
				}
				// §11.9.2: the body type needs '<', and null < x is invalid (§11.2.3); Eclipse
				// answers invalid even for a single element, so does Fennec (#316)
				if (key == null) {
					addWarning("sortedBy key is null for element " + element + " — sortedBy is invalid");
					return OclInvalid.INSTANCE;
				}
				keys.add(key);
			}
			// Sort by pre-computed keys using cross-type numeric comparison
			Integer[] indices = new Integer[elements.size()];
			for (int i = 0; i < indices.length; i++) indices[i] = i;
			// Strings sort by collation in the oclLocale, like '<' (#329)
			Locale locale = resolveOclLocale();
			Arrays.sort(indices, (i, j) -> OclStdlib.compareOcl(keys.get(i), keys.get(j), locale));
			// sortedBy on Set/OrderedSet → OclOrderedSet; on Sequence → Sequence
			List<Object> sorted;
			if (source instanceof Set<?> || source instanceof OclOrderedSet<?>) {
				sorted = new OclOrderedSet<>(elements.size());
			} else {
				sorted = new ArrayList<>(elements.size());
			}
			for (int idx : indices) sorted.add(elements.get(idx));
			return sorted;
		} finally {
			env = previousEnv;
		}
	}

	private Object iteratorClosure(Collection<?> source, List<Variable> iterVars,
			OclExpression body) {
		// §11.9.1: Result = OrderedSet if source is ordered, Set otherwise
		// OclBag extends ArrayList but is unordered — check before List
		boolean isOrdered = source instanceof List<?> && !(source instanceof OclBag<?>);
		Collection<Object> result = isOrdered
				? new OclOrderedSet<>()
				: new OclSet<>();
		List<Object> workList = new ArrayList<>(source);
		int iterations = 0;
		OclEvalEnvironment previousEnv = env;
		try {
			while (!workList.isEmpty()) {
				if (++iterations > options.maxClosureIterations()) {
					addError("Closure iteration limit exceeded: " + options.maxClosureIterations());
					return OclInvalid.INSTANCE;
				}
				if (checkTimeout()) {
					addError("Evaluation timeout exceeded");
					return OclInvalid.INSTANCE;
				}
				Object element = workList.remove(0);
				if (!result.add(element)) {
					continue; // already visited
				}
				env = previousEnv.nested(iterVars.get(0).getName(), element);
				Object bodyResult = eval(body);
				// §11.9.1 closure maps over including(body): an invalid body is invalid (#316);
				// a null body adds nothing
				if (bodyResult == OclInvalid.INSTANCE) {
					return OclInvalid.INSTANCE;
				}
				if (bodyResult instanceof Collection<?> nested) {
					workList.addAll(nested);
				} else if (bodyResult != null) {
					workList.add(bodyResult);
				}
			}
			return result;
		} finally {
			env = previousEnv;
		}
	}

	// --- Message Expression (GAP-6) ---

	@Override
	public Object caseMessageExp(MessageExp exp) {
		return addError("MessageExp (^^ operator) is not yet supported — "
				+ "requires an OclMessageProvider extension point (see design decisions)");
	}

	// --- Fallback ---

	@Override
	public Object defaultCase(EObject object) {
		// A node of a language built on OCL, nested in an OCL expression — QVT-O's
		// list[T]->first() — is the host's to evaluate, with what this evaluation has bound
		OclContext ctx = env.getContext();
		if (object instanceof OclExpression foreign && ctx != null
				&& ctx.foreignExpressionEvaluator() != null) {
			return wrapNull(ctx.foreignExpressionEvaluator().apply(foreign, env.bindingsSinceRoot()));
		}
		return addError("Unsupported expression type: " + object.eClass().getName());
	}

	// --- Internal helpers ---

	/**
	 * Whether the deadline has passed — and remembers that it has.
	 *
	 * <p>Remembering matters because of what happens after: an operation that collects, and
	 * whose body answered {@code invalid} because the deadline had passed, finishes its loop
	 * with what it had gathered so far and would return that as an ordinary value. A caller of
	 * plain {@code evaluate} would receive a truncated collection that looks complete (#191).
	 */
	private boolean checkTimeout() {
		if (timedOut) {
			return true;
		}
		timedOut = deadlineNanos != 0 && System.nanoTime() > deadlineNanos;
		return timedOut;
	}

	private Object[] evaluateArguments(List<OclExpression> argExps) {
		Object[] args = new Object[argExps.size()];
		for (int i = 0; i < argExps.size(); i++) {
			args[i] = eval(argExps.get(i));
		}
		return args;
	}

	private boolean isNullSafeOperation(String opName) {
		return switch (opName) {
			case "oclIsUndefined", "oclIsInvalid", "=", "<>",
				 "oclIsKindOf", "oclIsTypeOf", "oclAsType", "oclAsSet", "oclType", "toString" -> true;
			default -> false;
		};
	}

	private boolean isBooleanThreeValuedOp(String opName) {
		return switch (opName) {
			case "and", "or", "implies", "xor", "not" -> true;
			default -> false;
		};
	}

	/**
	 * Evaluates boolean operations with three-valued logic per OCL v2.4 §11.3.1.
	 * Handles short-circuit: {@code false and invalid = false},
	 * {@code true or invalid = true}, {@code false implies invalid = true}.
	 */
	private Object evaluateThreeValuedBoolean(String opName, Object source, Object[] args) {
		Boolean src = source instanceof Boolean b ? b : null;
		Object argValue = args.length > 0 ? args[0] : null;
		Boolean arg = argValue instanceof Boolean b ? b : null;

		// The determinate cases first (short-circuits), then OCL v2.4 §11.5.4: "Otherwise invalid
		// if either self or b is invalid. Otherwise null if either self or b is null." (#313)
		Object determinate = switch (opName) {
			case "not" -> src != null ? !src : null;
			case "and" -> {
				if (Boolean.FALSE.equals(src) || Boolean.FALSE.equals(arg)) yield false;
				yield src != null && arg != null ? true : null;
			}
			case "or" -> {
				if (Boolean.TRUE.equals(src) || Boolean.TRUE.equals(arg)) yield true;
				yield src != null && arg != null ? false : null;
			}
			case "implies" -> {
				if (Boolean.FALSE.equals(src) || Boolean.TRUE.equals(arg)) yield true;
				yield src != null && arg != null ? false : null;
			}
			case "xor" -> src != null && arg != null ? src ^ arg : null;
			default -> OclInvalid.INSTANCE;
		};
		if (determinate != null) {
			return determinate;
		}
		boolean unary = "not".equals(opName);
		if (source == OclInvalid.INSTANCE || (!unary && argValue == OclInvalid.INSTANCE)) {
			return OclInvalid.INSTANCE;
		}
		if (!isBooleanOrNull(source) || (!unary && !isBooleanOrNull(argValue))) {
			Object offending = isBooleanOrNull(source) ? argValue : source;
			addError("Operand of '" + opName + "' must be Boolean, got: " + offending.getClass().getSimpleName());
			return OclInvalid.INSTANCE;
		}
		return null;
	}

	private static boolean isBooleanOrNull(Object value) {
		return value == null || value instanceof Boolean;
	}

	/**
	 * Checks null/invalid source values and returns the appropriate result
	 * based on {@link OclEvaluationOptions#nullHandling()}.
	 *
	 * @return the error value to return, or {@code null} if evaluation should proceed
	 */
	private Object checkNullInvalid(Object source, String context) {
		return checkNullInvalid(source, context, false);
	}

	/**
	 * @param navigation whether the {@code null} source is being navigated rather than called.
	 *     Under {@link NullHandling#LENIENT} the two differ: navigation answers {@code null},
	 *     which is what the option promises ("null property access produces null"), while a
	 *     <em>call</em> proceeds so that the standard library and the registered operation
	 *     providers still get to dispatch. That is not a nicety — QVT-O evaluates every
	 *     expression leniently and resolves its module-level helpers, which have no
	 *     {@code self}, through exactly that path. A call the providers cannot handle still
	 *     ends as invalid, one step later.
	 */
	private Object checkNullInvalid(Object source, String context, boolean navigation) {
		if (source == OclInvalid.INSTANCE) {
			return OclInvalid.INSTANCE;
		}
		if (source == null) {
			if (options.nullHandling() == NullHandling.STRICT) {
				return addError("Null source for " + context);
			}
			if (!navigation) {
				return null;
			}
			// LENIENT navigation yields null — as the sentinel, not as Java null, because a
			// caller cannot tell Java null from "proceed with evaluation", which is what this
			// method returns in the ordinary case. eval() unwraps the sentinel one level up,
			// so the expression answers null and a longer chain keeps propagating it.
			//
			// And it says so. Leniency exists to keep a result usable, not to hide that
			// something was missing: a generator writing an empty spot where a name was
			// expected should be able to tell its author which expression came up empty. A
			// warning rather than an error, because an unset value rendering as nothing is
			// ordinary in that setting — the run stays successful.
			addWarning("Null source for " + context + " — evaluated as null (lenient)");
			return OCL_NULL;
		}
		// Source is valid — return null to indicate "proceed with evaluation"
		return null;
	}

	private Object evaluateAllInstances(Object typeObj) {
		// Types whose instances are known without a model (§8.2.2, A.2.3.1, #328): the literals
		// of an enumeration, Boolean's two values, OclVoid's null; OclInvalid has none
		if (typeObj instanceof EEnum eEnum) {
			Set<Object> literals = new OclSet<>();
			for (EEnumLiteral literal : eEnum.getELiterals()) {
				literals.add(literal.getInstance());
			}
			return literals;
		}
		if (typeObj instanceof PrimitiveType pt && "Boolean".equals(pt.getName())) {
			return new OclSet<>(List.of(true, false));
		}
		if (typeObj instanceof VoidType) {
			Set<Object> voidInstances = new OclSet<>();
			voidInstances.add(null);
			return voidInstances;
		}
		if (typeObj instanceof InvalidType) {
			return OclInvalid.INSTANCE;
		}
		OclContext ctx = env.getContext();
		if (ctx == null || ctx.extent() == null) {
			return addError("allInstances() requires a model extent in the evaluation context");
		}
		if (typeObj instanceof EClass eClass) {
			Collection<EObject> instances = ctx.extent().getAllInstances(eClass);
			if (instances.size() > options.maxCollectionSize()) {
				return addError("allInstances() result size " + instances.size()
						+ " exceeds maximum allowed size: " + options.maxCollectionSize());
			}
			return new OclSet<>(instances);
		}
		return addError("allInstances() requires an EClass type argument, got: " + typeObj);
	}

	private Object dispatchCustomOperation(String opName, Object source, Object[] args) {
		// An operation taking as many arguments as the call passes is looked for first, so
		// that a no-argument and a one-argument operation of the same name stop hiding each
		// other. Only if none matches that way is the arity ignored, which is how this
		// always worked — several operations declare no parameter types at all and are
		// nevertheless called with arguments.
		Object matched = dispatchCustomOperation(opName, source, args, true);
		if (matched != OclStdlib.NOT_FOUND) {
			return matched;
		}
		return dispatchCustomOperation(opName, source, args, false);
	}

	/**
	 * Calls a provider's implementation and keeps its failure inside the diagnostics channel.
	 *
	 * <p>A provider is third-party code — a QVT-O blackbox, an M2T library, a caller's own
	 * operation. Before #182 an unchecked exception from one tore down the whole evaluation and
	 * surfaced wherever the caller happened to be, which in an EMF delegate is an
	 * {@code IllegalStateException} on every {@code eGet}. It is an {@code invalid} value with a
	 * diagnostic now, like every other failure inside an expression.
	 */
	private Object invokeProvider(OclOperation op, Object source, Object[] args) {
		try {
			return op.implementation().apply(source, args);
		} catch (RuntimeException failure) {
			if (failure instanceof OclControlFlowSignal) {
				// A language on top of OCL steering its own control flow — QVT-O's raise
				// travelling to the except that catches it. Not a failure, and not ours to stop.
				throw failure;
			}
			if (failure instanceof OclOperationException rejected) {
				// The operation rejects the call by design, in its own words (#373)
				addError(rejected.getMessage());
				return OclInvalid.INSTANCE;
			}
			addError("Custom operation '" + op.name() + "' failed: " + failure);
			return OclInvalid.INSTANCE;
		}
	}

	private Object dispatchCustomOperation(String opName, Object source, Object[] args,
			boolean requireMatchingArity) {
		// §8.1.14.3: most-specific-type-first dispatch
		// Priority: exact match > widening (Integer→Real) > OclAny/AnyType catch-all
		// OCL §7.4.7: null (OclVoid) conforms to all types → first named match wins
		//
		// Within one priority the first match wins, whichever provider it came from. An
		// exact match always did, by returning on the spot; a catch-all did not, because
		// the candidate was overwritten — so which provider answered depended on the order
		// they were bound in. That mattered little while only one provider could exist.
		OclOperation fallback = null;
		OclOperation wideningMatch = null;
		for (OclOperationProvider provider : customProviders) {
			for (OclOperation op : provider.getOperations()) {
				if (!opName.equals(op.name())) {
					continue;
				}
				if (requireMatchingArity && op.parameterTypes().size() != args.length) {
					continue;
				}
				// Null source: OclVoid conforms to all → first matching op wins
				if (source == null) {
					return invokeProvider(op, source, args);
				}
				EClassifier ownerType = op.ownerType();
				// Exact primitive type match
				if (ownerType instanceof PrimitiveType pt) {
					String typeName = pt.getName();
					if (OclStdlib.matchesPrimitiveType(source, typeName)) {
						return invokeProvider(op, source, args);
					}
					// Widening: Integer→Real. The first is kept, as for an exact match:
					// several providers may define the same name, and which one answers
					// must not depend on the order they happen to be bound in.
					if ("Real".equals(typeName) && OclNumbers.isInteger(source)) {
						if (wideningMatch == null) {
							wideningMatch = op;
						}
						continue;
					}
					// OclAny catches all
					if ("OclAny".equals(typeName)) {
						if (fallback == null) {
							fallback = op;
						}
						continue;
					}
					continue;
				}
				// AnyType catches all
				if (ownerType instanceof AnyType) {
					if (fallback == null) {
						fallback = op;
					}
					continue;
				}
				// Other types: use isCompatibleOwner
				if (isCompatibleOwner(ownerType, source)) {
					return invokeProvider(op, source, args);
				}
			}
		}
		// Widening match before catch-all
		if (wideningMatch != null) {
			return wideningMatch.implementation().apply(source, args);
		}
		if (fallback != null) {
			return fallback.implementation().apply(source, args);
		}
		return OclStdlib.NOT_FOUND;
	}

	private static boolean isCompatibleOwner(EClassifier ownerType, Object source) {
		if (ownerType instanceof AnyType) {
			return true;
		}
		// OCL §7.4.7: OclVoid (null) conforms to all types
		if (source == null) {
			return true;
		}
		if (ownerType instanceof PrimitiveType pt) {
			String typeName = pt.getName();
			// §8.2.1.10: OclAny matches everything (catch-all dispatch)
			if ("OclAny".equals(typeName)) {
				return true;
			}
			// Exact type match first
			if (OclStdlib.matchesPrimitiveType(source, typeName)) {
				return true;
			}
			// OCL §11.5.1: Integer conforms to Real (widening)
			if ("Real".equals(typeName) && OclNumbers.isInteger(source)) {
				return true;
			}
			return false;
		}
		if (!(ownerType instanceof OclType) && ownerType instanceof EClassifier ec) {
			// A metamodel classifier: the operation is defined on its instances (#156)
			return ec.isInstance(source);
		}
		if (ownerType instanceof CollectionType) {
			return source instanceof Collection<?>;
		}
		return true; // unknown type → allow (backward compat)
	}

	private Object addError(String message) {
		diagnostics.add(new BasicDiagnostic(Diagnostic.ERROR, SOURCE_ID, 0, message, nodeData()));
		return OclInvalid.INSTANCE;
	}

	/**
	 * Takes the origin warnings of an {@code invalid} initialiser back out of the diagnostics,
	 * to be reported where the variable is read as a value (#461).
	 *
	 * <p>{@code oclIsInvalid()} and {@code oclIsUndefined()} are how an expression handles an
	 * {@code invalid}; a {@code let} whose body does no more than that with the value has
	 * handled it, and nothing is reported. What is reported belongs to the read that uses the
	 * value, which is where the {@code invalid} escapes.
	 *
	 * @param mark the size of the diagnostics before the initialiser was evaluated
	 */
	private List<String> withholdInvalidOrigins(int mark) {
		List<String> held = new ArrayList<>();
		for (Iterator<Diagnostic> it = diagnostics.listIterator(mark); it.hasNext();) {
			Diagnostic diagnostic = it.next();
			if (diagnostic.getCode() == OclResult.INVALID_ORIGIN) {
				held.add(diagnostic.getMessage());
				it.remove();
			}
		}
		return held;
	}

	/** Reports what {@link #withholdInvalidOrigins(int)} held, at the read that uses it (#461). */
	private void releaseHeldInvalidOrigins(Variable variable) {
		List<String> held = heldInvalidOrigins.put(variable, List.of());
		if (held != null) {
			held.forEach(this::addInvalidOrigin);
		}
	}

	/**
	 * Whether the expression is the source of {@code oclIsInvalid()} or {@code oclIsUndefined()}
	 * — the test an author writes for a value that may be {@code invalid}.
	 */
	private static boolean absorbsInvalid(OclExpression exp) {
		return exp.eContainer() instanceof OperationCallExp test && test.getOwnedSource() == exp
				&& ("oclIsInvalid".equals(test.getName()) || "oclIsUndefined".equals(test.getName()));
	}

	/**
	 * Says where an {@code invalid} comes from (#304).
	 *
	 * <p>A standard-library operation answers {@code invalid} for values it is not defined
	 * for — {@code first()} of an empty collection, {@code at()} out of range, a division by
	 * zero (OCL v2.4 §11). That is the correct value, but without a word it travels on silently
	 * and ends as the text {@code OclInvalid} in a log or a generated file, with nothing to tell
	 * which expression produced it. So it is reported where it originates — from valid source
	 * and arguments — and not again while it propagates.
	 *
	 * <p>A warning, as for a null navigated leniently: {@code invalid} is a value of the
	 * language, and testing for it is ordinary. Where the call is tested on the spot —
	 * {@code coll->first().oclIsUndefined()} — the author expects it, and nothing is said.
	 */
	private void reportInvalidOrigin(OperationCallExp exp, Object result, Object source,
			Object[] args) {
		if (result != OclInvalid.INSTANCE || source == OclInvalid.INSTANCE) {
			return;
		}
		for (Object arg : args) {
			if (arg == OclInvalid.INSTANCE) {
				return;
			}
		}
		if (absorbsInvalid(exp)) {
			return;
		}
		StringBuilder message = new StringBuilder("'").append(exp.getName()).append("' on ")
				.append(describeValue(source));
		if (args.length > 0) {
			message.append(" with ");
			for (int i = 0; i < args.length; i++) {
				message.append(i > 0 ? ", " : "").append(describeValue(args[i]));
			}
		}
		addInvalidOrigin(message.append(" is invalid").toString());
	}

	/** Records an origin warning, and remembers it as one a {@code let} may hold back (#461). */
	private void addInvalidOrigin(String message) {
		diagnostics.add(new BasicDiagnostic(Diagnostic.WARNING, SOURCE_ID,
				OclResult.INVALID_ORIGIN, message, nodeData()));
	}

	/** A value as a diagnostic names it: short, and by its OCL kind for a collection. */
	private static String describeValue(Object value) {
		if (value == null) {
			return "null";
		}
		if (value instanceof Collection<?> collection) {
			String kind = value instanceof OclOrderedSet<?> ? "OrderedSet"
					: value instanceof OclBag<?> ? "Bag"
					: value instanceof Set<?> ? "Set"
					: "Sequence";
			return collection.isEmpty() ? "an empty " + kind
					: (kind.startsWith("O") ? "an " : "a ") + kind + " of " + collection.size();
		}
		if (value instanceof String text) {
			return "'" + (text.length() > 40 ? text.substring(0, 40) + "…" : text) + "'";
		}
		if (value instanceof Number || value instanceof Boolean) {
			return value.toString();
		}
		if (value == OclUnlimitedNatural.INSTANCE) {
			return "*";
		}
		if (value instanceof EObject eo) {
			return "a " + eo.eClass().getName();
		}
		return "a " + value.getClass().getSimpleName();
	}

	/**
	 * Records a warning: something an author should know about that does not make the result
	 * unusable. {@code isSuccess()} stays true, because it looks at ERROR and above.
	 */
	private void addWarning(String message) {
		diagnostics.add(new BasicDiagnostic(Diagnostic.WARNING, SOURCE_ID, 0, message, nodeData()));
	}

	/**
	 * The node a diagnostic is about, as the data of that diagnostic.
	 *
	 * <p>Whoever parsed the expression knows where the node stands; the evaluator only knows which
	 * node it is. Passing it on is what lets the two be joined — see {@link #currentNode}.
	 */
	private Object[] nodeData() {
		return currentNode == null ? null : new Object[] { currentNode };
	}

	/**
	 * Resolves a structural feature against the runtime EClass with 1-entry caching.
	 *
	 * <p>At parse time, feature references are resolved against the <em>static</em> type.
	 * At runtime, the object may be a different concrete type (e.g. after {@code any()},
	 * {@code first()}, or in iterator bodies). When the static feature doesn't belong
	 * to the runtime EClass, we fall back to name-based lookup.
	 *
	 * <p><b>1-entry cache optimization:</b> In iterator bodies ({@code select}, {@code collect},
	 * {@code forAll}, ...), the same feature is accessed on many objects of the <em>same</em>
	 * EClass — often hundreds or thousands of times. The cache stores the last
	 * (EClass, input feature) → output feature mapping, turning repeated lookups into
	 * two reference comparisons (~1 ns) instead of {@code getFeatureID()} (~5–10 ns each).
	 *
	 * <p>Example: {@code self.employees->collect(e | e.name)} with 1000 employees:
	 * <ul>
	 *   <li>Iteration 1: cache miss → {@code getFeatureID()} + resolve → cache filled</li>
	 *   <li>Iterations 2–1000: cache hit → two {@code ==} checks → return cached feature</li>
	 * </ul>
	 *
	 * <p>Uses {@code getFeatureID(sf)} which is O(1) for generated models (compiled
	 * feature ID constants) and O(n) only for dynamic models where n is the number
	 * of features.
	 *
	 * @param eo the runtime EObject
	 * @param sf the statically resolved feature from the AST
	 * @return the feature valid for {@code eo.eGet()}, possibly name-resolved
	 */
	/**
	 * OCL v2.4 §7.4.3 / §9.3.41 [2]: "A variable declaration inside a let must have a declared
	 * type and an initial value"; §9.3.26: so must the result of iterate. Fennec infers the type
	 * like Eclipse OCL does, and enforces the declaration under
	 * {@link OclEvaluationOptions#specStrict()} only (#326). Checked here rather than in the
	 * parser: the flag is an evaluation option, and a parsed expression is cached and evaluated
	 * under whichever options a caller passes.
	 *
	 * @return the error result, or {@code null} when the declaration is acceptable
	 */
	private Object requireDeclaredType(String what, Variable variable) {
		if (options.specStrict() && variable.getType() == null) {
			return addError("The " + what + " '" + variable.getName()
					+ "' has no declared type (OCL v2.4 §7.4.3; required under specStrict)");
		}
		return null;
	}

	/** Marks "no pre-state applies here" for {@link #preStateValue}. */
	private static final Object NO_PRE_STATE = new Object();

	/**
	 * The value of {@code object.feature@pre} (OCL v2.4 §7.5.14, A.3.2.2 (vii), #323): the
	 * feature's value before the operation, read on the object the source denotes now. An object
	 * the operation created has no pre-state — invalid. Outside a postcondition there is no
	 * pre-state at all; the current value is used and a WARNING says so.
	 *
	 * @return the value, or {@link #NO_PRE_STATE} when the current value is to be read
	 */
	private Object preStateValue(EObject object, EStructuralFeature feature) {
		if (preStateSnapshot == PreStateSnapshot.EMPTY) {
			addWarning("'" + feature.getName() + "@pre' is evaluated without a pre-state — the"
					+ " current value is used (@pre is defined in postconditions only, OCL v2.4 §7.5.14)");
			return NO_PRE_STATE;
		}
		if (!preStateSnapshot.hasFeatureValues()) {
			return NO_PRE_STATE;
		}
		EStructuralFeature own = object.eClass().getEStructuralFeature(feature.getName());
		if (own != null && preStateSnapshot.hasFeatureValue(object, own)) {
			return widenInteger(navigationValue(object, own, preStateSnapshot.getFeatureValue(object, own)));
		}
		if (!preStateSnapshot.existedBefore(object)) {
			addWarning("'" + feature.getName() + "@pre' of an object the operation created has no"
					+ " pre-state — it is invalid");
			return OclInvalid.INSTANCE;
		}
		return NO_PRE_STATE;
	}

	/** Turns the standard library's {@link OclStdlib.ArgumentError} into an ERROR and invalid (#314). */
	private Object reportArgumentError(Object result) {
		return result instanceof OclStdlib.ArgumentError error ? addError(error.message()) : result;
	}

	/**
	 * A property the object's class does not have — a typo the parser could only keep as a
	 * placeholder because the source type was not known (#153). Reported as an ERROR with an
	 * invalid result instead of letting {@code eGet} throw out of {@code evaluate()}
	 * (A.2.4.3: an undefined attribute access is invalid, #327).
	 */
	private Object unknownProperty(EObject eo, EStructuralFeature sf) {
		return addError("Unknown property '" + sf.getName() + "' on " + eo.eClass().getName());
	}

	private EStructuralFeature resolveFeature(EObject eo, EStructuralFeature sf) {
		EClass eClass = eo.eClass();

		// 1-entry cache: hit when same (EClass, feature) as last call
		if (eClass == lastResolvedClass && sf == lastResolvedInput) {
			return lastResolvedOutput;
		}

		// Cache miss — perform actual resolution
		EStructuralFeature resolved = sf;
		if (eClass.getFeatureID(sf) == -1) {
			EStructuralFeature byName = eClass.getEStructuralFeature(sf.getName());
			if (byName != null) {
				resolved = byName;
			}
		}

		// Update cache
		lastResolvedClass = eClass;
		lastResolvedInput = sf;
		lastResolvedOutput = resolved;

		return resolved;
	}

	/**
	 * Reads a property value using the accessor cache.
	 * For generated models uses LambdaMetafactory accessors,
	 * for dynamic models uses cached eGet-based accessors.
	 */
	private Object getProperty(EObject eo, EStructuralFeature sf) {
		return accessorCache.getAccessor(eo, sf).get(eo);
	}

	/**
	 * Tries the property interceptor from the OclContext, if present.
	 *
	 * @return the intercepted value, or {@link OclContext#PROPERTY_NOT_HANDLED} if not intercepted
	 */
	/**
	 * The operation of the class, own or inherited, with this name and number of parameters.
	 *
	 * <p>Of several operations of that name and arity — Ecore's
	 * {@code getEStructuralFeature(Integer)} and {@code (String)} — the one whose parameters the
	 * argument values fit (#460). The first declared where none does, so that what a call
	 * reports is the operation it names.
	 */
	private static EOperation findOperation(EClass eClass, String name, Object[] args) {
		EOperation firstOfArity = null;
		for (EOperation candidate : eClass.getEAllOperations()) {
			if (!candidate.getName().equals(name) || candidate.getEParameters().size() != args.length) {
				continue;
			}
			if (firstOfArity == null) {
				firstOfArity = candidate;
			}
			if (argumentsFit(candidate, args)) {
				return candidate;
			}
		}
		return firstOfArity;
	}

	/**
	 * The arguments of a call as the operation declares them: an OCL Integer is a {@code Long}
	 * and an OCL Real a {@code BigDecimal}, while a generated {@code eInvoke} casts to the
	 * instance class of the parameter — {@code int} for an {@code EInt} (#460).
	 */
	private static EList<Object> invocationArguments(EOperation operation, Object[] args) {
		if (args.length == 0) {
			return ECollections.emptyEList();
		}
		List<Object> converted = new ArrayList<>(args.length);
		for (int i = 0; i < args.length; i++) {
			converted.add(OclValues.toEcore(args[i], operation.getEParameters().get(i).getEType()));
		}
		return new BasicEList<>(converted);
	}

	/** Whether each argument value is an instance of its parameter's type; null fits any. */
	private static boolean argumentsFit(EOperation operation, Object[] args) {
		for (int i = 0; i < args.length; i++) {
			EClassifier parameterType = operation.getEParameters().get(i).getEType();
			if (args[i] != null && parameterType != null && !parameterType.isInstance(args[i])) {
				return false;
			}
		}
		return true;
	}

	private Object tryPropertyInterceptor(EObject target, String propName) {
		OclContext ctx = env.getContext();
		if (ctx != null && ctx.propertyInterceptor() != null) {
			return ctx.propertyInterceptor().apply(target, propName);
		}
		return OclContext.PROPERTY_NOT_HANDLED;
	}

	private static Collection<Object> preserveKind(Collection<?> source, List<Object> elements) {
		return OclCollectionUtil.preserveCollectionKind(source, elements);
	}

	/**
	 * Widens Integer to Long for internal consistency.
	 * EMF eGet() returns Integer for EInt attributes, but OCL
	 * operates on Long internally. This avoids Long/Integer
	 * mismatch in collection operations (includes, count, etc.).
	 */
	private static Object widenInteger(Object value) {
		if (value instanceof Integer || value instanceof Short || value instanceof Byte) {
			return ((Number) value).longValue();
		}
		return value;
	}

	/**
	 * Whether a call was written with the arrow operator ({@code ->}).
	 *
	 * <p>Read from the AST (#171). It used to be read from an {@code Adapter}, and by the
	 * adapter's <em>class name</em> — so a compiled unit lost it in the store, and a rename or
	 * any other adapter of that name would have changed what an expression means.
	 */
	private static boolean isArrowCall(EObject exp) {
		return exp instanceof CallExp call && call.isIsArrow();
	}

	// --- oclLocale Support (OCL v2.4 §11.2.1) ---

	/**
	 * Resolves the prevailing OCL locale from the environment.
	 * Parses the {@code oclLocale} variable (format: {@code "language_country"})
	 * into a {@link Locale}. Falls back to {@link Locale#US} if not set or malformed.
	 */
	private Locale resolveOclLocale() {
		Object localeValue = env.lookup("oclLocale");
		if (localeValue instanceof String localeStr && !localeStr.isEmpty()) {
			return parseOclLocale(localeStr);
		}
		return Locale.US;
	}

	/**
	 * Parses an OCL locale string (e.g. {@code "en_us"}, {@code "fr_CA"}, {@code "de"})
	 * into a {@link Locale}.
	 */
	static Locale parseOclLocale(String localeStr) {
		String[] parts = localeStr.split("_");
		return switch (parts.length) {
			case 1 -> Locale.of(parts[0]);
			case 2 -> Locale.of(parts[0], parts[1]);
			default -> Locale.of(parts[0], parts[1], parts[2]);
		};
	}

	// --- Def-Property Support (Complete OCL def: constraints) ---

	/**
	 * Looks up a def-property entry for the given EClass and feature name,
	 * including supertypes.
	 */
	private DefRegistry.DefEntry lookupDefProperty(EClass eClass, String featureName) {
		DefRegistry.DefEntry entry = defProperties.get(new DefRegistry.DefKey(eClass, featureName));
		if (entry != null) {
			return entry;
		}
		for (EClass superType : eClass.getEAllSuperTypes()) {
			entry = defProperties.get(new DefRegistry.DefKey(superType, featureName));
			if (entry != null) {
				return entry;
			}
		}
		return null;
	}

	/** {@link #lookupDefProperty(EClass, String)} for the derive map. */
	private DefRegistry.DefEntry lookupDeriveProperty(EClass eClass, String featureName) {
		return lookupIn(deriveProperties, eClass, featureName);
	}

	/** The {@code body:} a document states for this operation, supertypes included. */
	private DefRegistry.DefEntry lookupBody(EClass eClass, EOperation operation) {
		DefRegistry.BodyKey key = DefRegistry.BodyKey.of(eClass, operation);
		DefRegistry.DefEntry entry = documentBodies.get(key);
		if (entry != null) {
			return entry;
		}
		for (EClass superType : eClass.getEAllSuperTypes()) {
			entry = documentBodies.get(key.on(superType));
			if (entry != null) {
				return entry;
			}
		}
		return null;
	}

	/** Entry lookup by (classifier, name), supertypes included. */
	private static DefRegistry.DefEntry lookupIn(Map<DefRegistry.DefKey, DefRegistry.DefEntry> entries,
			EClass eClass, String name) {
		DefRegistry.DefEntry entry = entries.get(new DefRegistry.DefKey(eClass, name));
		if (entry != null) {
			return entry;
		}
		for (EClass superType : eClass.getEAllSuperTypes()) {
			entry = entries.get(new DefRegistry.DefKey(superType, name));
			if (entry != null) {
				return entry;
			}
		}
		return null;
	}

	/**
	 * Evaluates a def-property body expression with {@code self} bound to the target object.
	 */
	private Object evaluateDefBody(OclExpression body, EObject target) {
		OclEvalEnvironment previousEnv = env;
		OclContext defContext = OclContext.of(target);
		env = OclEvalEnvironment.root(defContext);
		try {
			return eval(body);
		} finally {
			env = previousEnv;
		}
	}
}
