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
package org.eclipse.fennec.m2x.qvtd.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.impl.EPackageRegistryImpl;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.api.OclEngine;

/**
 * Immutable configuration for creating {@link QvtdEngine} instances.
 *
 * <p>Bundles the mandatory {@link OclConfiguration} for the underlying OCL
 * evaluator, plus optional blackbox registry and unit resolvers. Use the
 * {@link Builder} to construct instances:
 * <pre>
 * QvtdConfiguration config = QvtdConfiguration.builder(oclConfig)
 *     .blackboxRegistry(myRegistry)
 *     .addUnitResolver(myResolver)
 *     .build();
 * </pre>
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
public final class QvtdConfiguration {

	private final OclConfiguration oclConfiguration;
	private final OclEngine oclEngine;
	private final EPackage.Registry packageRegistry;
	private final ResourceSet resourceSet;
	private final QvtdBlackboxRegistry blackboxRegistry;
	private final List<QvtdUnitResolver> unitResolvers;
	private final boolean blackboxEnabled;
	private final Set<String> allowedBlackboxModules;
	private final boolean unitResolverEnabled;
	private final boolean discoverUnitResolvers;
	private final Set<String> allowedUnitModules;
	private final int maxBlackboxLibraries;
	private final int maxUnitResolvers;
	private final int maxRelationDepth;
	private final int maxBindings;
	/**
	 * Default execution timeout: 30,000 ms. The size limits bound what a transformation can
	 * build in one step; what grows slowly is bounded by time only, so an execution has a
	 * deadline unless the embedder sets {@code timeoutMs(0)} (#261).
	 */
	public static final long DEFAULT_TIMEOUT_MS = 30_000;

	/**
	 * Default ceiling on the trace records of one run, across all relations — the same as
	 * QVT-O's (#284).
	 */
	public static final int DEFAULT_MAX_TRACE_RECORDS = 1_000_000;

	private final long timeoutMs;
	private final int maxTraceRecords;
	private final boolean deleteUnmatched;

	private QvtdConfiguration(Builder builder) {
		this.oclConfiguration = builder.oclConfiguration;
		this.oclEngine = builder.oclEngine;
		this.packageRegistry = withContributions(builder);
		this.resourceSet = builder.resourceSet;
		this.blackboxRegistry = builder.blackboxRegistry;
		this.unitResolvers = Collections.unmodifiableList(new ArrayList<>(builder.unitResolvers));
		this.blackboxEnabled = builder.blackboxEnabled;
		this.allowedBlackboxModules = Set.copyOf(builder.allowedBlackboxModules);
		this.unitResolverEnabled = builder.unitResolverEnabled;
		this.discoverUnitResolvers = builder.discoverUnitResolvers;
		this.allowedUnitModules = Set.copyOf(builder.allowedUnitModules);
		this.maxBlackboxLibraries = builder.maxBlackboxLibraries;
		this.maxUnitResolvers = builder.maxUnitResolvers;
		this.maxRelationDepth = builder.maxRelationDepth;
		this.maxBindings = builder.maxBindings;
		this.timeoutMs = builder.timeoutMs;
		this.maxTraceRecords = builder.maxTraceRecords;
		this.deleteUnmatched = builder.deleteUnmatched;
	}

	/**
	 * Returns the OCL engine this configuration was given, or {@code null} if the engine
	 * is to be derived from {@link #oclConfiguration()}.
	 *
	 * <p>Supplying an engine is how QVT-R uses the one that was configured elsewhere — the
	 * injected service under OSGi, or one built with {@code OclEngines.create(...)} in
	 * plain Java — with its cache and its operation providers.
	 *
	 * @return the OCL engine, or {@code null}
	 */
	public OclEngine oclEngine() {
		return oclEngine;
	}

	public OclConfiguration oclConfiguration() {
		return oclConfiguration;
	}

	/**
	 * Returns the registry used for metamodel resolution, never {@code null}.
	 *
	 * <p>This is the single place where the fallback to the global registry is
	 * applied: unless a caller supplied one, this is {@link EPackage.Registry#INSTANCE}.
	 * Nothing below the engine reads the static registry on its own (D42).
	 *
	 * @return the package registry
	 */
	public EPackage.Registry packageRegistry() {
		if (packageRegistry != null) {
			return packageRegistry;
		}
		if (resourceSet != null) {
			return resourceSet.getPackageRegistry();
		}
		return EPackage.Registry.INSTANCE;
	}

	/**
	 * Returns the resource set this configuration was given, or {@code null}.
	 *
	 * <p>Only its {@linkplain ResourceSet#getPackageRegistry() package registry} is used
	 * for resolution today; nothing is loaded through it.
	 *
	 * @return the resource set, or {@code null}
	 */
	public ResourceSet resourceSet() {
		return resourceSet;
	}

	/**
	 * Returns the blackbox registry, or {@code null} if none configured.
	 */
	public QvtdBlackboxRegistry blackboxRegistry() {
		return blackboxRegistry;
	}

	public List<QvtdUnitResolver> unitResolvers() {
		return unitResolvers;
	}

	/**
	 * Returns whether blackbox library imports are enabled (D29).
	 * Defaults to {@code false}.
	 */
	public boolean blackboxEnabled() {
		return blackboxEnabled;
	}

	/**
	 * Returns the allow-list of blackbox module qualified names.
	 * Empty means all are allowed (when {@link #blackboxEnabled()} is {@code true}).
	 */
	public Set<String> allowedBlackboxModules() {
		return allowedBlackboxModules;
	}

	/**
	 * Returns whether unit resolver imports are enabled (D29).
	 * Defaults to {@code false}.
	 */
	public boolean unitResolverEnabled() {
		return unitResolverEnabled;
	}

	/**
	 * Returns the allow-list of unit module qualified names.
	 * Empty means all are allowed (when {@link #unitResolverEnabled()} is {@code true}).
	 */
	public Set<String> allowedUnitModules() {
		return allowedUnitModules;
	}

	/**
	 * Returns the maximum number of blackbox libraries (D29).
	 */
	/**
	 * Whether the engine also asks {@link QvtdUnitResolver} implementations it finds itself,
	 * beyond the ones this configuration names.
	 *
	 * <p>Off by default, and deliberately a decision of its own rather than something
	 * {@link #unitResolverEnabled()} implies: with an empty {@link #allowedUnitModules()}
	 * every name is permitted, so switching discovery on there would let anything on the
	 * class path answer an import.
	 *
	 * @return {@code true} if implementations are discovered
	 */
	public boolean discoverUnitResolvers() {
		return discoverUnitResolvers;
	}

	public int maxBlackboxLibraries() {
		return maxBlackboxLibraries;
	}

	/**
	 * Returns the maximum number of unit resolvers (D29).
	 */
	public int maxUnitResolvers() {
		return maxUnitResolvers;
	}

	/**
	 * Returns the maximum relation call depth (M-R2).
	 * Prevents stack overflow from mutually recursive where-clauses.
	 * Defaults to 200.
	 */
	public int maxRelationDepth() {
		return maxRelationDepth;
	}

	/**
	 * Returns the maximum number of binding sets during pattern matching (M-R3).
	 * Prevents combinatorial explosion from cross-products.
	 * Defaults to 10,000.
	 */
	public int maxBindings() {
		return maxBindings;
	}

	/**
	 * Returns the execution timeout in milliseconds (M-R4).
	 * Defaults to {@value #DEFAULT_TIMEOUT_MS}; zero means no timeout.
	 */
	public long timeoutMs() {
		return timeoutMs;
	}

	/**
	 * Returns the maximum number of trace records one run may hold, across all relations (M-R8).
	 * Defaults to {@value #DEFAULT_MAX_TRACE_RECORDS}.
	 */
	public int maxTraceRecords() {
		return maxTraceRecords;
	}

	/**
	 * Whether an enforce run deletes the target objects that no valid binding requires
	 * (§7.10.2, #352). Defaults to {@code true}.
	 *
	 * @return {@code true} if unmatched target objects are deleted
	 */
	public boolean deleteUnmatched() {
		return deleteUnmatched;
	}

	/**
	 * Creates a builder that uses the given OCL engine.
	 *
	 * @param oclEngine the engine to evaluate OCL expressions with, must not be {@code null}
	 * @return a new builder
	 */
	/**
	 * Creates a builder that needs no OCL knowledge.
	 *
	 * <p>The engine built from this configuration evaluates relation expressions with a default
	 * OCL engine that the factory creates. Use {@link #builder(OclEngine)} to run on an
	 * engine that already exists — the injected service under OSGi — or
	 * {@link #builder(OclConfiguration)} to configure the OCL side as well.
	 *
	 * @return a new builder
	 */
	public static Builder builder() {
		return new Builder();
	}

	public static Builder builder(OclEngine oclEngine) {
		return new Builder(Objects.requireNonNull(oclEngine, "oclEngine must not be null"));
	}

	public static Builder builder(OclConfiguration oclConfiguration) {
		return new Builder(oclConfiguration);
	}


	/**
	 * The registry the builder's contributions make effective: a local registry holding the
	 * contributed packages, falling back to what would have applied without them — the explicit
	 * registry, the resource set's, the global one (#212).
	 */
	private static EPackage.Registry withContributions(Builder builder) {
		if (builder.contributedPackages.isEmpty()) {
			return builder.packageRegistry;
		}
		EPackage.Registry base = builder.packageRegistry != null ? builder.packageRegistry
				: builder.resourceSet != null ? builder.resourceSet.getPackageRegistry()
						: EPackage.Registry.INSTANCE;
		// The registry stays the delegate, so what is put into it later still answers, and its
		// entries are copied in, so that a scan of this registry — what resolves a metamodel or
		// a package qualifier by name — reads them too (#450)
		EPackage.Registry local = new EPackageRegistryImpl(base);
		local.putAll(base);
		for (EPackage contributed : builder.contributedPackages) {
			local.put(contributed.getNsURI(), contributed);
		}
		return local;
	}

	public static final class Builder {

		private final OclConfiguration oclConfiguration;
		private final OclEngine oclEngine;
		private EPackage.Registry packageRegistry;
		private final List<EPackage> contributedPackages = new ArrayList<>();
		private ResourceSet resourceSet;
		private QvtdBlackboxRegistry blackboxRegistry;
		private final List<QvtdUnitResolver> unitResolvers = new ArrayList<>();
		private boolean blackboxEnabled;
		private Set<String> allowedBlackboxModules = Set.of();
		private boolean unitResolverEnabled;
		private boolean discoverUnitResolvers;
		private Set<String> allowedUnitModules = Set.of();
		private int maxBlackboxLibraries = 10;
		private int maxUnitResolvers = 5;
		private int maxRelationDepth = 200;
		private int maxBindings = 10_000;
		private long timeoutMs = DEFAULT_TIMEOUT_MS;
		private int maxTraceRecords = DEFAULT_MAX_TRACE_RECORDS;
		private boolean deleteUnmatched = true;

		private Builder(OclConfiguration oclConfiguration) {
			this.oclConfiguration = Objects.requireNonNull(oclConfiguration, "oclConfiguration must not be null");
			this.oclEngine = null;
		}

		private Builder() {
			this.oclConfiguration = null;
			this.oclEngine = null;
		}

		private Builder(OclEngine oclEngine) {
			this.oclConfiguration = null;
			this.oclEngine = oclEngine;
		}

		/**
		 * Sets the registry used to resolve the transformation's typed models
		 * and every metamodel type below them.
		 *
		 * <p>Defaults to {@link EPackage.Registry#INSTANCE}, which is the correct
		 * answer in plain Java, where no model version ambiguity exists. Supply your
		 * own registry under OSGi, or wherever two versions of one nsURI can coexist:
		 * the engine then resolves exactly the packages you resolved and verified
		 * yourself, and forms no opinion about which version an nsURI names (D42).
		 *
		 * @param registry the package registry, must not be {@code null}
		 * @return this builder
		 */
		/**
		 * Sets the resource set whose package registry resolves the transformation's typed models.
		 *
		 * <p>This is the form to reach for: a {@link ResourceSet} is what EMF hands
		 * around, and under OSGi it is what {@code emf.osgi} injects — a configured,
		 * isolated stack arrives as a resource set, not as a bare registry.
		 *
		 * <p>Only the resource set's package registry is used; nothing is loaded through
		 * it. If a registry is set as well, that registry wins — the more specific
		 * setting beats the more general one (D42).
		 *
		 * @param resourceSet the resource set, must not be {@code null}
		 * @return this builder
		 */
		public Builder resourceSet(ResourceSet resourceSet) {
			this.resourceSet = Objects.requireNonNull(resourceSet, "resourceSet must not be null");
			return this;
		}

		public Builder packageRegistry(EPackage.Registry registry) {
			this.packageRegistry = Objects.requireNonNull(registry, "registry must not be null");
			return this;
		}

		/**
		 * Contributes a metamodel: it answers for its nsURI ahead of whatever registry applies —
		 * local to this configuration, nothing leaks into the global registry (#212).
		 * {@link #packageRegistry(EPackage.Registry)} and the resource set stay the injection
		 * points for a managed registry.
		 *
		 * @param ePackage the metamodel, must carry an nsURI
		 * @return this builder
		 */
		public Builder registerPackage(EPackage ePackage) {
			Objects.requireNonNull(ePackage, "ePackage must not be null");
			Objects.requireNonNull(ePackage.getNsURI(), "the package carries no nsURI");
			this.contributedPackages.add(ePackage);
			return this;
		}

		/**
		 * Sets the blackbox registry for resolving blackbox libraries.
		 *
		 * @param registry the blackbox registry
		 * @return this builder
		 */
		public Builder blackboxRegistry(QvtdBlackboxRegistry registry) {
			this.blackboxRegistry = Objects.requireNonNull(registry, "registry must not be null");
			return this;
		}

		public Builder addUnitResolver(QvtdUnitResolver resolver) {
			this.unitResolvers.add(Objects.requireNonNull(resolver, "resolver must not be null"));
			return this;
		}

		public Builder unitResolvers(List<QvtdUnitResolver> resolvers) {
			this.unitResolvers.clear();
			this.unitResolvers.addAll(Objects.requireNonNull(resolvers, "resolvers must not be null"));
			return this;
		}

		/**
		 * Enables or disables blackbox library imports (D29).
		 * Defaults to {@code false}.
		 */
		public Builder blackboxEnabled(boolean enabled) {
			this.blackboxEnabled = enabled;
			return this;
		}

		/**
		 * Sets the allow-list of blackbox module qualified names.
		 * Empty means all are allowed when blackbox is enabled.
		 */
		public Builder allowedBlackboxModules(Set<String> modules) {
			this.allowedBlackboxModules = Objects.requireNonNull(modules, "modules must not be null");
			return this;
		}

		/**
		 * Enables or disables unit resolver imports (D29).
		 * Defaults to {@code false}.
		 */
		public Builder unitResolverEnabled(boolean enabled) {
			this.unitResolverEnabled = enabled;
			return this;
		}

		/**
		 * Sets the allow-list of unit module qualified names.
		 * Empty means all are allowed when unit resolver is enabled.
		 */
		/**
		 * Lets the engine ask {@link QvtdUnitResolver} implementations it discovers, on top
		 * of the ones named here — through {@link java.util.ServiceLoader} in plain Java,
		 * through the service registry under OSGi.
		 *
		 * <p>Requires {@link #unitResolverEnabled(boolean)}, and counts towards
		 * {@link #maxUnitResolvers(int)} as one resolver. Off by default: with an empty
		 * {@link #allowedUnitModules(Set)} every name is permitted, so this would otherwise
		 * quietly let anything on the class path answer an import.
		 *
		 * @param discover whether to discover implementations
		 * @return this builder
		 */
		public Builder discoverUnitResolvers(boolean discover) {
			this.discoverUnitResolvers = discover;
			return this;
		}

		public Builder allowedUnitModules(Set<String> modules) {
			this.allowedUnitModules = Objects.requireNonNull(modules, "modules must not be null");
			return this;
		}

		/**
		 * Sets the maximum number of blackbox libraries (D29).
		 * Defaults to 10.
		 */
		public Builder maxBlackboxLibraries(int max) {
			if (max <= 0) {
				throw new IllegalArgumentException("maxBlackboxLibraries must be positive: " + max);
			}
			this.maxBlackboxLibraries = max;
			return this;
		}

		/**
		 * Sets the maximum number of unit resolvers (D29).
		 * Defaults to 5.
		 */
		public Builder maxUnitResolvers(int max) {
			if (max <= 0) {
				throw new IllegalArgumentException("maxUnitResolvers must be positive: " + max);
			}
			this.maxUnitResolvers = max;
			return this;
		}

		/**
		 * Sets the maximum relation call depth (M-R2).
		 * Defaults to 200.
		 */
		public Builder maxRelationDepth(int max) {
			if (max <= 0) {
				throw new IllegalArgumentException("maxRelationDepth must be positive: " + max);
			}
			this.maxRelationDepth = max;
			return this;
		}

		/**
		 * Sets the maximum number of binding sets during pattern matching (M-R3).
		 * Defaults to 10,000.
		 */
		public Builder maxBindings(int max) {
			if (max <= 0) {
				throw new IllegalArgumentException("maxBindings must be positive: " + max);
			}
			this.maxBindings = max;
			return this;
		}

		/**
		 * Sets the execution timeout in milliseconds (M-R4).
		 * Defaults to {@value QvtdConfiguration#DEFAULT_TIMEOUT_MS}; zero means no timeout.
		 */
		public Builder timeoutMs(long ms) {
			if (ms < 0) {
				throw new IllegalArgumentException("timeoutMs must not be negative: " + ms);
			}
			this.timeoutMs = ms;
			return this;
		}

		/**
		 * Sets the maximum number of trace records one run may hold, across all relations (M-R8).
		 * Reaching it is reported as an error (#284). Defaults to
		 * {@value QvtdConfiguration#DEFAULT_MAX_TRACE_RECORDS}.
		 */
		public Builder maxTraceRecords(int max) {
			if (max <= 0) {
				throw new IllegalArgumentException("maxTraceRecords must be positive: " + max);
			}
			this.maxTraceRecords = max;
			return this;
		}

		/**
		 * Sets whether an enforce run deletes the target objects that no valid binding requires.
		 * §7.10.2 deletes them — "delete the objects bound to the variables of domain k" when no
		 * source binding makes the relation hold for them — so a re-execution after a change in
		 * the source equals a fresh one (§7.6). {@code false} keeps everything the target model
		 * held, e.g. objects a user added by hand. Defaults to {@code true} (#352).
		 */
		public Builder deleteUnmatched(boolean delete) {
			this.deleteUnmatched = delete;
			return this;
		}

		public QvtdConfiguration build() {
			return new QvtdConfiguration(this);
		}
	}
}
