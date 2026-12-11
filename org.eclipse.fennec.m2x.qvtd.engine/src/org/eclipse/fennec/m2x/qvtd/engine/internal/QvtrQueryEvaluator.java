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

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.EParameter;
import org.eclipse.fennec.m2x.model.ocl.OclExpression;
import org.eclipse.fennec.m2x.model.ocl.OperationCallExp;
import org.eclipse.fennec.m2x.model.ocl.Variable;
import org.eclipse.fennec.m2x.model.ocl.VariableExp;
import org.eclipse.fennec.m2x.model.qvtbase.Function;
import org.eclipse.fennec.m2x.model.qvtbase.Pattern;
import org.eclipse.fennec.m2x.model.qvtbase.Predicate;
import org.eclipse.fennec.m2x.model.qvtrelation.Relation;
import org.eclipse.fennec.m2x.model.qvtrelation.RelationCallExp;
import org.eclipse.fennec.m2x.model.qvtrelation.RelationalTransformation;
import org.eclipse.fennec.m2x.qvtd.api.QvtdExecutionException;

/**
 * Evaluates QVT-R query functions (§7.11.1.5) and pre-computes where-clause
 * variable bindings.
 *
 * <p>Extracted from {@link QvtrEvaluator} for testability. Handles query
 * resolution from the transformation's synthetic {@code _queries} EClass,
 * query body evaluation, and blackbox query delegation.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
public class QvtrQueryEvaluator {

	private final RelationalTransformation transformation;
	private final QvtrOclCallback oclCallback;
	private final QvtrBlackboxBridge blackboxBridge;
	private final QueryDepth depth;

	public QvtrQueryEvaluator(RelationalTransformation transformation,
			QvtrOclCallback oclCallback, QvtrBlackboxBridge blackboxBridge) {
		this(transformation, oclCallback, blackboxBridge, new QueryDepth(DEFAULT_MAX_QUERY_DEPTH));
	}

	/**
	 * @param transformation the transformation whose queries are resolved
	 * @param oclCallback how an expression is evaluated
	 * @param blackboxBridge the bridge for body-less queries, may be {@code null}
	 * @param depth the shared depth counter — a query may call a query, and only a counter that
	 *            outlives one call can tell recursion from nesting
	 */
	public QvtrQueryEvaluator(RelationalTransformation transformation, QvtrOclCallback oclCallback,
			QvtrBlackboxBridge blackboxBridge, QueryDepth depth) {
		this.transformation = transformation;
		this.oclCallback = oclCallback;
		this.blackboxBridge = blackboxBridge;
		this.depth = Objects.requireNonNull(depth, "depth must not be null");
	}

	/** The depth limit a query evaluator built without one enforces. */
	static final int DEFAULT_MAX_QUERY_DEPTH = 1000;

	/**
	 * How deep the current chain of query calls is, shared by everything that evaluates a query
	 * of one run.
	 *
	 * <p>A QVT-R query may call a query, and nothing stopped it: a query calling itself recursed
	 * through the OCL operation provider until the JVM's stack ran out — and a
	 * {@code StackOverflowError} is an {@code Error}, so the engine's {@code catch (Exception)}
	 * did not turn it into a diagnostic; it killed the calling thread (#181). Relations have had
	 * such a counter all along ({@code QvtrEvaluator.relationCallDepth}); queries have one now,
	 * against the same {@code maxRelationDepth}.
	 */
	public static final class QueryDepth {

		private final int max;
		private int current;

		/**
		 * @param max how deep a chain of query calls may go
		 */
		public QueryDepth(int max) {
			this.max = max;
		}

		/**
		 * Enters a query call.
		 *
		 * @param queryName the query being entered, for the message
		 * @throws QvtdExecutionException if the chain is already at the limit
		 */
		void enter(String queryName) {
			if (current >= max) {
				throw new QvtdExecutionException(
						"Query call depth limit exceeded (%d) in query '%s'".formatted(max, queryName));
			}
			current++;
		}

		void leave() {
			current--;
		}
	}

	/**
	 * Pre-computes where-clause variable bindings that can be resolved before
	 * enforcement. Handles predicates of the form {@code var = expr} where
	 * {@code var} is unbound and {@code expr} can be evaluated (including
	 * query calls, §7.11.1.5).
	 */
	public void preComputeWhereBindings(Relation relation, Map<String, Object> bindings) {
		Pattern where = relation.getWhere();
		if (where == null) {
			return;
		}

		for (Predicate predicate : where.getPredicate()) {
			OclExpression expr = predicate.getConditionExpression();
			if (expr instanceof RelationCallExp) {
				continue; // Handled in evaluateWhereClause
			}
			if (!(expr instanceof OperationCallExp eqOp) || !"=".equals(eqOp.getName())
					|| eqOp.getOwnedArguments().isEmpty()) {
				continue;
			}

			// var = expr, or expr = var
			OclExpression source = eqOp.getOwnedSource();
			OclExpression argument = eqOp.getOwnedArguments().get(0);
			if (!bindFromOtherSide(source, argument, bindings)) {
				bindFromOtherSide(argument, source, bindings);
			}
		}
	}

	/**
	 * Binds the variable on one side of {@code =} to the value of the other side, if the
	 * variable is unbound and the other side reads only variables the binding holds.
	 *
	 * <p>The value may be null: null is a value of every type (§8.3.9), so {@code l = null}
	 * binds {@code l} the way {@code l = 'x'} binds it, and the variable is bound, not
	 * unresolved. Only a variable nothing gives a value to is unresolved (#457).
	 *
	 * @return whether this side was an unbound variable
	 */
	private boolean bindFromOtherSide(OclExpression side, OclExpression other,
			Map<String, Object> bindings) {
		if (!(side instanceof VariableExp varExp) || varExp.getReferredVariable() == null) {
			return false;
		}
		Variable variable = varExp.getReferredVariable();
		if (bindings.containsKey(variable.getName())) {
			return false;
		}
		// An expression that reads what nothing has bound yet — a target variable, say — is not
		// evaluated here: enforcing binds it, and the predicate is evaluated again afterwards
		Set<String> read = new LinkedHashSet<>(QvtrFreeVariables.of(other));
		read.remove("self"); // an operation call's implicit source, no variable of the relation
		if (bindings.keySet().containsAll(read)) {
			bindings.put(variable.getName(), evaluateExprWithQueries(other, bindings));
		}
		return true;
	}

	/**
	 * Evaluates an expression, resolving query calls (§7.11.1.5) from the
	 * transformation's Function definitions.
	 */
	public Object evaluateExprWithQueries(OclExpression expr, Map<String, Object> bindings) {
		if (expr instanceof OperationCallExp opCall) {
			Function query = resolveQuery(opCall.getName());
			if (query != null) {
				return evaluateQueryCall(query, opCall, bindings);
			}
		}
		return oclCallback.evaluate(expr, bindings);
	}

	/**
	 * Resolves a query Function by name from the transformation's synthetic
	 * {@code _queries} EClass.
	 */
	public Function resolveQuery(String name) {
		if (name == null) {
			return null;
		}
		for (EClassifier classifier : transformation.getEClassifiers()) {
			if ("_queries".equals(classifier.getName()) && classifier instanceof EClass queriesClass) {
				for (EOperation op : queriesClass.getEOperations()) {
					if (op instanceof Function f && name.equals(f.getName())) {
						return f;
					}
				}
			}
		}
		return null;
	}

	/**
	 * Evaluates a query Function call (§7.11.1.5). Binds the query's parameters
	 * to the argument values and evaluates the queryExpression.
	 */
	public Object evaluateQueryCall(Function query, OperationCallExp callExpr,
			Map<String, Object> callerBindings) {
		OclExpression queryBody = query.getQueryExpression();
		if (queryBody == null) {
			// Blackbox query (§7.8): delegate to registered blackbox library
			return blackboxBridge.evaluateBlackboxQuery(query, callExpr, callerBindings);
		}

		depth.enter(query.getName());
		try {
			return evaluateBody(query, callExpr, queryBody, callerBindings);
		} finally {
			depth.leave();
		}
	}

	private Object evaluateBody(Function query, OperationCallExp callExpr, OclExpression queryBody,
			Map<String, Object> callerBindings) {
		// Build parameter bindings
		Map<String, Object> paramBindings = new HashMap<>();
		EList<EParameter> params = query.getEParameters();
		List<OclExpression> args = callExpr.getOwnedArguments();
		for (int i = 0; i < Math.min(params.size(), args.size()); i++) {
			Object argValue = oclCallback.evaluate(args.get(i), callerBindings);
			paramBindings.put(params.get(i).getName(), argValue);
		}

		// Evaluate query body with parameter bindings
		return oclCallback.evaluate(queryBody, paramBindings);
	}
}
