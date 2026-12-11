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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.eclipse.fennec.m2x.model.ocl.Variable;
import org.eclipse.fennec.m2x.model.qvtbase.Domain;
import org.eclipse.fennec.m2x.model.qvtrelation.Relation;
import org.eclipse.fennec.m2x.model.qvtrelation.RelationDomain;

/**
 * Manages implicit trace records for QVT-R transformations.
 *
 * <p>Per the QVT v1.3 spec, when a top-level or non-top relation executes
 * successfully, a trace record is created linking the source bindings to the
 * target bindings. These trace records are consulted when a relation is
 * invoked via {@code RelationCallExp} in a when-clause to look up pre-existing
 * bindings, or in a where-clause to verify that a relation has been established.
 *
 * <p>Trace records are keyed by the relation and indexed by the root variable
 * values (arguments) of each domain, matching the order of domains in the relation.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
public class QvtrTraceManager {

	private static final Logger LOG = Logger.getLogger(QvtrTraceManager.class.getName());

	/**
	 * Warn threshold: logs a warning when this many records accumulate per relation.
	 */
	private static final int TRACE_WARN_THRESHOLD = 10_000;

	private final int maxTraceRecords;

	/**
	 * A single trace record: the full variable bindings for a successful relation execution.
	 */
	public record TraceRecord(Relation relation, Map<String, Object> bindings) {
		public TraceRecord {
			Objects.requireNonNull(relation);
			Objects.requireNonNull(bindings);
			// Not Map.copyOf: a [?] root without a match is bound to null, and the relation holds
			// for that binding too (#349)
			bindings = Collections.unmodifiableMap(new HashMap<>(bindings));
		}
	}

	/**
	 * The records of one relation, and an index of them by the value bound at each root
	 * variable (#446).
	 *
	 * <p>A when call asks for the records that bind the arguments it has: {@code
	 * ClassToClass(sc, tc)} of a bound {@code sc} and a free {@code tc}. Without the index that
	 * is every record of the relation tested one by one, once per binding of the caller, which
	 * is a run that grows with the square of the model. With it, the records that bind {@code
	 * sc} to that one object are all that is read.
	 */
	private static final class RelationTraces {

		private final List<TraceRecord> records = new ArrayList<>();

		/** Per root variable position, the records by the value bound there; null is a value. */
		private final List<Map<Object, List<TraceRecord>>> byPosition = new ArrayList<>();

		void add(TraceRecord record, List<String> rootVarNames) {
			records.add(record);
			while (byPosition.size() < rootVarNames.size()) {
				byPosition.add(new HashMap<>());
			}
			for (int i = 0; i < rootVarNames.size(); i++) {
				Object value = record.bindings().get(rootVarNames.get(i));
				byPosition.get(i).computeIfAbsent(value, v -> new ArrayList<>()).add(record);
			}
		}

		/**
		 * The records worth testing for these arguments: those of the bound position with the
		 * fewest, or all of them where every argument is a wildcard. Each keeps the order the
		 * records were added in, so the first match is the first one recorded.
		 */
		List<TraceRecord> candidates(List<Object> arguments) {
			List<TraceRecord> fewest = records;
			int positions = Math.min(byPosition.size(), arguments.size());
			for (int i = 0; i < positions; i++) {
				if (arguments.get(i) == null) {
					continue; // a wildcard says nothing about which records can match
				}
				List<TraceRecord> bucket = byPosition.get(i).get(arguments.get(i));
				if (bucket == null) {
					return List.of();
				}
				if (bucket.size() < fewest.size()) {
					fewest = bucket;
				}
			}
			return fewest;
		}
	}

	private final Map<String, RelationTraces> tracesByRelation = new HashMap<>();
	/**
	 * The same records under the name of each relation they override, transitively (#447):
	 * "The overriding rule is executed in place of the overridden rule" (§7.11.1.4), so where
	 * an overriding relation ran, the relation it overrides holds — which is what a when call
	 * of that relation asks (§7.2.1). Kept apart from the records of the relation itself, so
	 * that a caller asking what one relation did still gets only that.
	 */
	private final Map<String, RelationTraces> overridingTraces = new HashMap<>();
	/** The root variable names of a relation, in call-argument order; read once per relation. */
	private final Map<Relation, List<String>> rootNames = new IdentityHashMap<>();
	/**
	 * Every record once: a relation that runs again for a binding it already holds for adds
	 * nothing, which is how the evaluator sees that a cycle of relations has reached its
	 * fixpoint (#349).
	 */
	private final Set<TraceRecord> known = new HashSet<>();

	/** Records held across all relations — what {@code maxTraceRecords} bounds. */
	private int recorded;

	/**
	 * Creates a trace manager with the given record limit.
	 *
	 * <p>The limit bounds the whole trace, as QVT-O's does (#284). It guards memory against a
	 * transformation that grows its trace with the model, and a bound per relation does not do
	 * that: a transformation with many relations could hold that many times the limit.
	 *
	 * @param maxTraceRecords maximum records across all relations (M-R8)
	 */
	public QvtrTraceManager(int maxTraceRecords) {
		this.maxTraceRecords = maxTraceRecords;
	}

	/**
	 * Records a trace entry for a successful relation execution.
	 *
	 * <p>Past {@code maxTraceRecords} the entry is dropped and {@code false} returned; the caller
	 * reports that (#284). The trace stops growing there, so a when-clause may miss what was
	 * executed afterwards.
	 *
	 * @param relation the relation that was executed
	 * @param bindings the complete variable bindings (source + target)
	 * @return {@code true} if the entry was recorded, {@code false} if the limit dropped it
	 */
	public boolean record(Relation relation, Map<String, Object> bindings) {
		String key = relation.getName();
		RelationTraces traces = tracesByRelation.computeIfAbsent(key, k -> new RelationTraces());
		TraceRecord record = new TraceRecord(relation, bindings);
		if (known.contains(record)) {
			return true;
		}
		if (recorded >= maxTraceRecords) {
			return false;
		}
		int size = traces.records.size();
		if (size == TRACE_WARN_THRESHOLD) {
			LOG.log(Level.WARNING,
					"Relation ''{0}'' has accumulated {1} trace records — possible memory issue",
					new Object[]{key, size});
		}
		List<String> roots = rootNames(relation);
		traces.add(record, roots);
		for (Relation overridden : overriddenBy(relation)) {
			if (!key.equals(overridden.getName())) { // same name, same records already
				overridingTraces.computeIfAbsent(overridden.getName(), k -> new RelationTraces())
						.add(record, roots);
			}
		}
		known.add(record);
		recorded++;
		return true;
	}

	/**
	 * The relations this one overrides, transitively; empty for most. A chain that leads back
	 * to a relation already seen stops there — a malformed script does not hang the run.
	 */
	private static List<Relation> overriddenBy(Relation relation) {
		List<Relation> chain = new ArrayList<>();
		Set<Relation> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		seen.add(relation);
		Object next = relation.getOverrides();
		while (next instanceof Relation overridden && seen.add(overridden)) {
			chain.add(overridden);
			next = overridden.getOverrides();
		}
		return chain;
	}

	/**
	 * The number of distinct records, which grows only when a relation holds for a binding it
	 * did not hold for before (#349).
	 *
	 * @return the number of records
	 */
	public int size() {
		return recorded;
	}

	/**
	 * Looks up trace records matching a RelationCallExp invocation.
	 *
	 * <p>Per §7.11.3.8, the arguments to a RelationCallExp correspond to the
	 * root variables of the relation's domains, ordered by domain order then
	 * by pattern order within each domain.
	 *
	 * <p>When called from a when-clause, this finds existing trace records
	 * where the provided argument values match the corresponding root variable
	 * bindings. Unbound arguments (null) are treated as wildcards.
	 *
	 * @param relation the relation being called
	 * @param arguments the argument values (may contain nulls for unbound)
	 * @return matching trace records, or empty list if none found
	 */
	public List<TraceRecord> lookup(Relation relation, List<Object> arguments) {
		return matching(tracesByRelation.get(relation.getName()), arguments);
	}

	/**
	 * The records that make the relation hold for these arguments: its own, and those of the
	 * relations overriding it, which ran in its place (§7.11.1.4, #447). This is what a when
	 * call asks — "the conditions under which the relationship needs to hold" (§7.2.1) — and
	 * an abstract relation, which never runs itself, answers only through them.
	 *
	 * @param relation the relation being called
	 * @param arguments the argument values (may contain nulls for unbound)
	 * @return the matching records, those of the relation itself first
	 */
	public List<TraceRecord> lookupHolding(Relation relation, List<Object> arguments) {
		List<TraceRecord> own = lookup(relation, arguments);
		RelationTraces overriding = overridingTraces.get(relation.getName());
		if (overriding == null) {
			return own;
		}
		List<TraceRecord> all = new ArrayList<>(own);
		all.addAll(matching(overriding, arguments));
		return all;
	}

	/** The records of one index that the arguments select, each read under its own roots. */
	private List<TraceRecord> matching(RelationTraces traces, List<Object> arguments) {
		if (traces == null || traces.records.isEmpty()) {
			return List.of();
		}
		// Only the records that bind an argument the call does are tested (#446)
		List<TraceRecord> matches = new ArrayList<>();
		for (TraceRecord record : traces.candidates(arguments)) {
			if (matchesArguments(record, rootNames(record.relation()), arguments)) {
				matches.add(record);
			}
		}
		return matches;
	}

	/**
	 * Whether the relation holds for these arguments, by its own trace or by that of a relation
	 * overriding it (#447).
	 */
	public boolean hasTrace(Relation relation, List<Object> arguments) {
		return !lookupHolding(relation, arguments).isEmpty();
	}

	/**
	 * The root variable names of a relation, in the order a call's arguments are given in
	 * (§7.11.3.8). A record of an overriding relation binds its own, which correspond to the
	 * overridden relation's by position (#447).
	 *
	 * @param relation the relation
	 * @return its root variable names
	 */
	public List<String> rootNames(Relation relation) {
		return rootNames.computeIfAbsent(relation, QvtrTraceManager::collectRootVarNames);
	}

	/**
	 * Collects root variable names from all domains of a relation,
	 * ordered by domain order then pattern order.
	 */
	static List<String> collectRootVarNames(Relation relation) {
		List<String> names = new ArrayList<>();
		for (Domain domain : relation.getDomain()) {
			if (domain instanceof RelationDomain rd) {
				for (Variable rootVar : rd.getRootVariable()) {
					names.add(rootVar.getName());
				}
			}
		}
		return names;
	}

	private boolean matchesArguments(TraceRecord record, List<String> rootVarNames,
			List<Object> arguments) {
		int argCount = Math.min(rootVarNames.size(), arguments.size());
		for (int i = 0; i < argCount; i++) {
			Object arg = arguments.get(i);
			if (arg == null) {
				continue; // Wildcard — matches anything
			}
			String varName = rootVarNames.get(i);
			Object traceValue = record.bindings().get(varName);
			if (!Objects.equals(arg, traceValue)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Clears all trace records.
	 */
	/**
	 * Every record of this run, in the order they were recorded.
	 *
	 * @return the records
	 */
	public List<TraceRecord> records() {
		List<TraceRecord> all = new ArrayList<>();
		tracesByRelation.values().forEach(traces -> all.addAll(traces.records));
		return all;
	}

	public void clear() {
		tracesByRelation.clear();
		overridingTraces.clear();
		rootNames.clear();
		known.clear();
		recorded = 0;
	}
}
