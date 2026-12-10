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

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.eclipse.emf.common.util.BasicEList;
import org.eclipse.emf.common.util.BasicEMap;
import org.eclipse.emf.common.util.Diagnostic;
import org.eclipse.emf.common.util.ECollections;
import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.common.util.EMap;
import org.eclipse.emf.ecore.EAnnotation;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EParameter;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.EValidator;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.fennec.m2x.model.compiled.CompiledUnit;
import org.eclipse.fennec.m2x.model.compiled.UnitNature;
import org.eclipse.fennec.m2x.model.ocl.AnyType;
import org.eclipse.fennec.m2x.model.ocl.CompleteOclDocument;
import org.eclipse.fennec.m2x.model.ocl.Constraint;
import org.eclipse.fennec.m2x.model.ocl.ConstraintKind;
import org.eclipse.fennec.m2x.model.ocl.OclExpression;
import org.eclipse.fennec.m2x.model.ocl.OclFactory;
import org.eclipse.fennec.m2x.ocl.api.CompleteOclContribution;
import org.eclipse.fennec.m2x.ocl.api.OclCacheKey;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.api.OclContext;
import org.eclipse.fennec.m2x.ocl.api.OclEngine;
import org.eclipse.fennec.m2x.ocl.api.OclEvaluationOptions;
import org.eclipse.fennec.m2x.ocl.api.OclExpressionCache;
import org.eclipse.fennec.m2x.ocl.api.OclExpressionParser;
import org.eclipse.fennec.m2x.ocl.api.OclOperation;
import org.eclipse.fennec.m2x.ocl.api.OclOperationProvider;
import org.eclipse.fennec.m2x.ocl.api.OclParseException;
import org.eclipse.fennec.m2x.ocl.api.OclParseResult;
import org.eclipse.fennec.m2x.ocl.api.OclParsedDocument;
import org.eclipse.fennec.m2x.ocl.api.OclParsedExpression;
import org.eclipse.fennec.m2x.ocl.api.OclResult;
import org.eclipse.fennec.m2x.ocl.api.OclStandardLibrary;
import org.eclipse.fennec.m2x.ocl.engine.internal.DefRegistry.BodyKey;
import org.eclipse.fennec.m2x.ocl.engine.internal.DefRegistry.DefEntry;
import org.eclipse.fennec.m2x.ocl.engine.internal.DefRegistry.DefKey;
import org.eclipse.fennec.m2x.unit.api.PreparedContext;
import org.eclipse.fennec.m2x.unit.api.Unit;
import org.eclipse.fennec.m2x.unit.api.UnitBinder;
import org.eclipse.fennec.m2x.unit.compile.UnitPackager;

/**
 * Plain Java implementation of the {@link OclEngine} facade.
 *
 * <p>This class has no OSGi dependencies and can be instantiated directly:
 * <pre>
 * OclConfiguration config = OclConfiguration.builder(parser).build();
 * OclEngine engine = new OclEngineImpl(config);
 * Object result = engine.evaluate("self.name", OclContext.of(myEObject));
 * </pre>
 *
 * <p>In an OSGi environment, use the {@code OclEngineComponent} DS adapter
 * that extends this class and injects dependencies via {@code @Reference}.
 *
 * <p>Thread safety: this class is thread-safe. The parser and extension lists
 * are safely shared, and each {@code evaluate()} call creates its own
 * evaluation environment (no shared mutable state during evaluation).
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
public class OclEngineImpl implements OclDelegateSupport {
	
	private static final Logger LOG = Logger.getLogger(OclEngineImpl.class.getName());

	private final OclExpressionParser parser;
	private final OclExpressionCache expressionCache;
	private final PropertyAccessorCache accessorCache;
	private final List<OclOperationProvider> configProviders = new CopyOnWriteArrayList<>();
	private final boolean configCustomOpsEnabled;
	private final OclEvaluationOptions defaultOptions;
	private final List<OclOperationProvider> defProviders = new CopyOnWriteArrayList<>();
	/** What each registered Complete OCL document put into effect, so it can be taken out. */
	private final Map<CompleteOclContribution, LoadedDefs> contributions = new ConcurrentHashMap<>();
	private final Map<CompleteOclDocument, LoadedDefs> documentContributions = new ConcurrentHashMap<>();
	private final Map<DefKey, DefEntry> defProperties = new ConcurrentHashMap<>();
	private final Map<DefKey, DefEntry> deriveProperties = new ConcurrentHashMap<>();
	private final Map<BodyKey, DefEntry> documentBodies = new ConcurrentHashMap<>();
	/** The pre- and postconditions documents state, per operation (#323). */
	private final Map<EOperation, List<Constraint>> documentConditions = new ConcurrentHashMap<>();
	private final Map<EClassifier, List<Constraint>> documentInvariants = new ConcurrentHashMap<>();
	private volatile OclEvaluationOptions delegateOptions;

	/**
	 * Creates a new engine from the given configuration.
	 *
	 * <p>The configuration bundles the parser, optional expression cache,
	 * and any pre-registered operation providers. Multiple engines can share
	 * the same configuration (and thus the same caches).
	 *
	 * @param config the engine configuration, must not be {@code null}
	 */
	public OclEngineImpl(OclConfiguration config) {
		Objects.requireNonNull(config, "config must not be null");
		this.parser = config.parser();
		this.expressionCache = config.expressionCache();
		this.accessorCache = new PropertyAccessorCache();
		this.configCustomOpsEnabled = config.customOperationsEnabled();
		this.defaultOptions = toDefaultOptions(config);
		this.delegateOptions = defaultOptions;
		this.configProviders.addAll(config.operationProviders());
	}

	/**
	 * Creates a new engine with the given parser and no expression cache.
	 *
	 * @param parser the OCL expression parser, must not be {@code null}
	 */
	public OclEngineImpl(OclExpressionParser parser) {
		this(OclConfiguration.builder(parser).build());
	}

	/**
	 * Creates a new engine with the given parser and optional expression cache.
	 *
	 * <p>When a cache is provided, both {@code parse} methods check the cache before
	 * parsing and store the outcome after parsing — the AST, or the failure, which the
	 * next call with the same key rethrows without parsing again. The cache can be shared
	 * across multiple engine instances.
	 *
	 * @param parser the OCL expression parser, must not be {@code null}
	 * @param cache the expression cache, or {@code null} for no caching
	 */
	public OclEngineImpl(OclExpressionParser parser, OclExpressionCache cache) {
		this(OclConfiguration.builder(parser).expressionCache(cache).build());
	}

	// --- Parsing ---

	@Override
	public OclExpression parse(String expression, EClassifier contextType) throws OclParseException {
		return parse(expression, contextType, Map.of());
	}

	@Override
	public OclExpression parse(String expression, EClassifier contextType, Map<String, EClassifier> variables)
			throws OclParseException {
		return parseWithDiagnostics(expression, contextType, variables).expression();
	}

	@Override
	public OclParsedExpression parseWithDiagnostics(String expression, EClassifier contextType)
			throws OclParseException {
		return parseWithDiagnostics(expression, contextType, Map.of());
	}

	@Override
	public OclParsedExpression parseWithDiagnostics(String expression, EClassifier contextType,
			Map<String, EClassifier> variables) throws OclParseException {
		Objects.requireNonNull(variables, "variables must not be null");
		if (expressionCache == null || contextType == null) {
			return parseUncached(expression, contextType, variables);
		}
		OclCacheKey key = OclCacheKey.of(expression, contextType, variables);
		Optional<OclParseResult> cached = expressionCache.lookup(key);
		if (cached.isPresent()) {
			return switch (cached.get()) {
				// the warnings are of the text, not of the call, so the parse that filled the
				// cache speaks for every later one (#440)
				case OclParseResult.Parsed parsed ->
					new OclParsedExpression(parsed.expression(), parsed.warnings());
				case OclParseResult.Failed failed -> throw failed.toException();
			};
		}
		try {
			OclParsedExpression parsed = parseUncached(expression, contextType, variables);
			expressionCache.store(key, new OclParseResult.Parsed(parsed.expression(), parsed.warnings()));
			return parsed;
		} catch (OclParseException e) {
			expressionCache.store(key, OclParseResult.Failed.of(e));
			throw e;
		}
	}

	private OclParsedExpression parseUncached(String expression, EClassifier contextType,
			Map<String, EClassifier> variables) throws OclParseException {
		return parser.parseWithDiagnostics(expression, contextType, variables);
	}

	@Override
	public List<Constraint> parseDocument(String oclDocument) throws OclParseException {
		return parser.parseDocument(oclDocument);
	}

	@Override
	public List<Constraint> parseDocument(String oclDocument, ResourceSet resourceSet)
			throws OclParseException {
		return parser.parseDocument(oclDocument, resourceSet);
	}

	@Override
	public OclParsedDocument parseDocumentWithDiagnostics(String oclDocument) throws OclParseException {
		return parser.parseDocumentWithDiagnostics(oclDocument, null);
	}

	@Override
	public OclParsedDocument parseDocumentWithDiagnostics(String oclDocument, ResourceSet resourceSet)
			throws OclParseException {
		return parser.parseDocumentWithDiagnostics(oclDocument,
				Objects.requireNonNull(resourceSet, "resourceSet must not be null"));
	}

	@Override
	public List<Constraint> loadDocument(String oclDocument) throws OclParseException {
		List<Constraint> constraints = parseDocument(oclDocument);
		load(constraints);
		return constraints;
	}

	/**
	 * Puts the {@code def:} constraints of a document into effect, and records what that added.
	 *
	 * <p>The record is what makes a contribution removable again: an attribute {@code def}
	 * becomes an entry in {@link #defProperties}, an operation {@code def} additionally an
	 * operation provider, and neither carries a mark saying where it came from.
	 *
	 * @param constraints the constraints of one document
	 * @return what this document added
	 */
	private LoadedDefs load(List<Constraint> constraints) {
		Set<DefKey> keys = new LinkedHashSet<>();
		List<OclOperationProvider> providers = new ArrayList<>();
		Set<DefKey> derivations = new LinkedHashSet<>();
		Set<BodyKey> bodies = new LinkedHashSet<>();
		List<Constraint> invariants = new ArrayList<>();
		List<Constraint> conditions = new ArrayList<>();
		for (Constraint c : constraints) {
			// pre: and post: are checked where the operation runs through the invocation
			// delegate, next to the annotation's own (OCL v2.4 §12.7, #323)
			if ((c.getKind() == ConstraintKind.PRE || c.getKind() == ConstraintKind.POST)
					&& c.getContextOperation() != null && c.getSpecification() != null) {
				documentConditions.computeIfAbsent(c.getContextOperation(),
						key -> Collections.synchronizedList(new ArrayList<>())).add(c);
				conditions.add(c);
				continue;
			}
			// inv: feeds the document validator (#204) — EMF's Diagnostician reaches it through
			// OclDocumentValidator, never through the annotation-driven delegates
			if (c.getKind() == ConstraintKind.INV && c.getContextClassifier() != null
					&& c.getSpecification() != null) {
				documentInvariants.computeIfAbsent(c.getContextClassifier(),
						key -> Collections.synchronizedList(new ArrayList<>())).add(c);
				invariants.add(c);
				continue;
			}
			// derive: becomes visible to OCL evaluation — a navigation prefers it over the
			// stored value; EMF's eGet stays untouched, that boundary is the annotations' (#204)
			if (c.getKind() == ConstraintKind.DERIVE && c.getContextClassifier() != null
					&& c.getContextProperty() != null && c.getSpecification() != null) {
				DefKey key = new DefKey(c.getContextClassifier(), c.getContextProperty().getName());
				deriveProperties.put(key, new DefEntry(c.getSpecification(), List.of(), false));
				derivations.add(key);
				continue;
			}
			// body: answers the operation call for OCL evaluation — before eInvoke, which for a
			// dynamic class has nothing to answer with; eInvoke itself stays the annotations' (#204)
			if (c.getKind() == ConstraintKind.BODY && c.getContextClassifier() != null
					&& c.getContextOperation() != null && c.getSpecification() != null) {
				List<String> paramNames = new ArrayList<>();
				for (EParameter p : c.getContextOperation().getEParameters()) {
					paramNames.add(p.getName());
				}
				BodyKey key = BodyKey.of(c.getContextClassifier(), c.getContextOperation());
				documentBodies.put(key, new DefEntry(c.getSpecification(), paramNames, false));
				bodies.add(key);
				continue;
			}
			// init: has no place at evaluation time — it speaks about object creation, which
			// only EMF's setting delegates see, and those read annotations (documented boundary)
			if (c.getKind() == ConstraintKind.DEF && c.getContextClassifier() != null
					&& c.getName() != null && c.getSpecification() != null) {
				EClassifier ctx = c.getContextClassifier();
				String featureName = c.getName();
				boolean isStatic = c.isIsStatic();

				if (c.getContextOperation() != null) {
					// Operation def: extract parameter names and register as custom operation
					EOperation syntheticOp = c.getContextOperation();
					List<String> paramNames = new ArrayList<>();
					for (EParameter p : syntheticOp.getEParameters()) {
						paramNames.add(p.getName());
					}
					DefKey key = new DefKey(ctx, featureName);
					defProperties.put(key, new DefEntry(c.getSpecification(), paramNames, isStatic));
					keys.add(key);
					providers.add(registerDefOperation(ctx, featureName, c.getSpecification(), paramNames));
				} else {
					// Attribute def: register for property lookup
					DefKey key = new DefKey(ctx, featureName);
					defProperties.put(key, new DefEntry(c.getSpecification(), List.of(), isStatic));
					keys.add(key);
				}
			}
		}
		return new LoadedDefs(keys, providers, derivations, bodies, invariants, conditions);
	}

	/** What one Complete OCL document put into effect, so that it can be taken out again. */
	private record LoadedDefs(Set<DefKey> properties, List<OclOperationProvider> providers,
			Set<DefKey> derivations, Set<BodyKey> bodies, List<Constraint> invariants,
			List<Constraint> conditions) {
	}

	@Override
	public List<OclExpression> documentConditions(EOperation operation, ConstraintKind kind) {
		List<Constraint> registered = documentConditions.get(operation);
		if (registered == null) {
			return List.of();
		}
		List<OclExpression> result = new ArrayList<>();
		synchronized (registered) {
			for (Constraint c : registered) {
				if (c.getKind() == kind) {
					result.add(c.getSpecification());
				}
			}
		}
		return result;
	}

	private OclOperationProvider registerDefOperation(EClassifier ctx, String opName,
			OclExpression body, List<String> paramNames) {
		// The operation is defined on the context classifier itself (#156)
		EClassifier ownerType = ctx;

		BiFunction<Object, Object[], Object> impl = (self, args) -> {
			if (!(self instanceof EObject eo)) {
				return null;
			}
			Map<String, Object> vars = new LinkedHashMap<>();
			for (int i = 0; i < paramNames.size() && i < args.length; i++) {
				vars.put(paramNames.get(i), args[i]);
			}
			OclContext evalCtx = OclContext.of(eo, vars);
			return evaluate(body, evalCtx);
		};

		// Use AnyType as return type placeholder — actual type is determined at runtime
		AnyType returnType = OclStandardLibrary.INSTANCE.oclAny();

		// One parameter per declared one, so that defs of the same name and different arity are
		// told apart by the dispatcher (#324); their types are not checked at the call (GAP-3)
		List<EClassifier> parameterTypes = Collections.nCopies(paramNames.size(), returnType);
		OclOperation op = new OclOperation(opName, ownerType, parameterTypes, returnType, impl);
		OclOperationProvider provider = () -> List.of(op);
		defProviders.add(provider);
		return provider;
	}

	// --- Evaluation ---

	@Override
	public Object evaluate(OclExpression expression, OclContext context) {
		return evaluate(expression, context, defaultOptions);
	}

	@Override
	public Object evaluate(OclExpression expression, OclContext context, OclEvaluationOptions options) {
		OclResult result = evaluateWithDiagnostics(expression, context, options);
		Object narrowed = narrowResult(result.value());
		return options.useEMFTypes() ? wrapTopLevelAsEMF(narrowed) : narrowed;
	}

	@Override
	public Object evaluate(String expression, OclContext context) throws OclParseException {
		EClassifier contextType = context.self() != null ? context.self().eClass() : null;
		OclExpression parsed = parse(expression, contextType);
		return evaluate(parsed, context);
	}


	@Override
	public OclResult evaluateWithDiagnostics(OclExpression expression, OclContext context,
			OclEvaluationOptions options) {
		Objects.requireNonNull(expression, "expression must not be null");
		Objects.requireNonNull(context, "context must not be null");
		Objects.requireNonNull(options, "options must not be null");

		OclEvalEnvironment env = OclEvalEnvironment.root(context);
		OclEvaluator evaluator = new OclEvaluator(env, options, getOperationProviders(options), accessorCache);
		evaluator.setDefProperties(defProperties);
		evaluator.setDeriveProperties(deriveProperties);
		evaluator.setDocumentBodies(documentBodies);
		return evaluator.evaluate(expression);
	}

	// --- Validation ---

	@Override
	public List<Diagnostic> validate(OclExpression expression, EClassifier contextType) {
		Objects.requireNonNull(expression, "expression must not be null");
		Objects.requireNonNull(contextType, "contextType must not be null");
		// The parser holds the type rules, as it applies them while it builds (GAP-3, #378)
		return parser.validate(expression, contextType);
	}

	// --- Extension: Complete OCL Documents ---

	@Override
	public void registerCompleteOclDocument(CompleteOclContribution contribution) {
		Objects.requireNonNull(contribution, "contribution must not be null");
		// Registering used to add the contribution to a list nobody read: the constraints of the
		// document had no effect, and the caller was told nothing (#185). Registering is loading.
		unregisterCompleteOclDocument(contribution);
		String text = Objects.requireNonNull(contribution.getDocumentText(),
				"the contribution has no document text");
		try {
			contributions.put(contribution, load(parseDocument(text)));
		} catch (OclParseException failure) {
			throw new IllegalArgumentException("The Complete OCL document of "
					+ contribution.getDocumentUri() + " cannot be parsed: " + failure.getMessage(),
					failure);
		}
	}

	@Override
	public void unregisterCompleteOclDocument(CompleteOclContribution contribution) {
		Objects.requireNonNull(contribution, "contribution must not be null");
		LoadedDefs loaded = contributions.remove(contribution);
		if (loaded == null) {
			return;
		}
		loaded.properties().forEach(defProperties::remove);
		defProviders.removeAll(loaded.providers());
		loaded.derivations().forEach(deriveProperties::remove);
		loaded.bodies().forEach(documentBodies::remove);
		for (Constraint condition : loaded.conditions()) {
			List<Constraint> registered = documentConditions.get(condition.getContextOperation());
			if (registered != null) {
				registered.remove(condition);
			}
		}
		for (Constraint invariant : loaded.invariants()) {
			List<Constraint> registered = documentInvariants.get(invariant.getContextClassifier());
			if (registered != null) {
				registered.remove(invariant);
			}
		}
	}

	@Override
	public CompiledUnit compileDocument(String qualifiedName, String oclDocument) throws OclParseException {
		Objects.requireNonNull(qualifiedName, "qualifiedName must not be null");
		Objects.requireNonNull(oclDocument, "oclDocument must not be null");
		CompleteOclDocument document = OclFactory.eINSTANCE.createCompleteOclDocument();
		document.setName(qualifiedName);
		// Deterministic, like the QVT-O intermediate package: the nsURI is part of the
		// canonical form, so it must not depend on where or when the compile ran
		document.setNsURI("http://www.eclipse.org/fennec/m2x/ocl/document/" + qualifiedName);
		document.setNsPrefix("ocldoc");
		document.getConstraints().addAll(parseDocument(oclDocument));
		CompiledUnit compiled = UnitPackager.compile("ocl", qualifiedName, document);
		// A document is installed, never started — an atlas or a store answers that
		// from the manifest, without loading the AST (#224)
		compiled.getManifest().setNature(UnitNature.LIBRARY);
		return compiled;
	}

	@Override
	public void registerCompleteOclDocument(CompleteOclDocument document) {
		Objects.requireNonNull(document, "document must not be null");
		unregisterCompleteOclDocument(document);
		documentContributions.put(document, load(document.getConstraints()));
	}

	@Override
	public void unregisterCompleteOclDocument(CompleteOclDocument document) {
		Objects.requireNonNull(document, "document must not be null");
		LoadedDefs loaded = documentContributions.remove(document);
		if (loaded == null) {
			return;
		}
		loaded.properties().forEach(defProperties::remove);
		defProviders.removeAll(loaded.providers());
		loaded.derivations().forEach(deriveProperties::remove);
		loaded.bodies().forEach(documentBodies::remove);
		for (Constraint condition : loaded.conditions()) {
			List<Constraint> registered = documentConditions.get(condition.getContextOperation());
			if (registered != null) {
				registered.remove(condition);
			}
		}
		for (Constraint invariant : loaded.invariants()) {
			List<Constraint> registered = documentInvariants.get(invariant.getContextClassifier());
			if (registered != null) {
				registered.remove(invariant);
			}
		}
	}

	@Override
	public void registerCompleteOclDocument(PreparedContext prepared, String qualifiedName) {
		Objects.requireNonNull(prepared, "prepared must not be null");
		Objects.requireNonNull(qualifiedName, "qualifiedName must not be null");
		Unit unit = prepared.unit(qualifiedName).orElseThrow(() -> new IllegalArgumentException(
				"the prepared context holds no unit '" + qualifiedName + "'"));
		if (!(unit instanceof Unit.Packaged packaged)
				|| !(packaged.document().getUnit() instanceof CompleteOclDocument document)) {
			throw new IllegalArgumentException("'" + qualifiedName
					+ "' is not a compiled Complete OCL document");
		}
		registerCompleteOclDocument(document);
	}

	@Override
	public UnitBinder unitBinder() {
		return new OclUnitBinder();
	}

	@Override
	public List<Constraint> documentInvariants(EClassifier classifier) {
		Objects.requireNonNull(classifier, "classifier must not be null");
		List<Constraint> registered = documentInvariants.get(classifier);
		if (registered == null) {
			return List.of();
		}
		synchronized (registered) {
			return List.copyOf(registered);
		}
	}

	// --- Postcondition Evaluation ---

	/**
	 * Evaluates a postcondition expression with the given pre-state snapshot.
	 * Used by the invocation delegate for postcondition evaluation with
	 * {@code @pre} support.
	 */
	@Override
	public Object evaluatePostcondition(OclExpression expression, OclContext context,
			PreStateSnapshot snapshot) {
		OclEvalEnvironment env = OclEvalEnvironment.root(context);
		OclEvaluator evaluator = new OclEvaluator(env, delegateOptions, getOperationProviders(delegateOptions), accessorCache);
		evaluator.setDefProperties(defProperties);
		evaluator.setDeriveProperties(deriveProperties);
		evaluator.setDocumentBodies(documentBodies);
		evaluator.setPreStateSnapshot(snapshot);
		OclResult result = evaluator.evaluate(expression);
		return narrowResult(result.value());
	}

	// --- EMF Delegate Registration ---

	/**
	 * Registers this engine as EMF delegate for invocation, setting, and
	 * validation under every {@linkplain OclDelegateUtil#SERVED_URIS served URI}.
	 *
	 * <p>This covers both the native Fennec OCL delegate URI
	 * ({@value OclDelegateUtil#DELEGATE_URI}) and the legacy Eclipse OCL Pivot
	 * delegate URI ({@value OclDelegateUtil#LEGACY_PIVOT_URI}), so that models
	 * authored against either evaluate using this engine. The same factory
	 * instance is shared across URIs; it reads the OCL expression from whichever
	 * served URI the model annotated (see
	 * {@link OclDelegateUtil#getAnnotationDetail}).
	 *
	 * <p>For standalone (non-OSGi) usage:
	 * <pre>
	 * OclEngine engine = new OclEngineImpl(parser);
	 * engine.installDelegates();
	 * </pre>
	 *
	 * @see #uninstallDelegates()
	 */
	public void installDelegates() {
		OclInvocationDelegateFactory invocationFactory = new OclInvocationDelegateFactory(this);
		OclSettingDelegateFactory settingFactory = new OclSettingDelegateFactory(this);
		OclValidationDelegateFactory validationFactory = new OclValidationDelegateFactory(this);

		for (String uri : OclDelegateUtil.SERVED_URIS) {
			EOperation.Internal.InvocationDelegate.Factory.Registry.INSTANCE
					.put(uri, invocationFactory);

			EStructuralFeature.Internal.SettingDelegate.Factory.Registry.INSTANCE
					.put(uri, settingFactory);

			EValidator.ValidationDelegate.Registry.INSTANCE
					.put(uri, validationFactory);
		}
	}

	/**
	 * Removes the Fennec OCL delegate registrations from the global EMF registries
	 * for every {@linkplain OclDelegateUtil#SERVED_URIS served URI}.
	 *
	 * @see #installDelegates()
	 */
	public void uninstallDelegates() {
		for (String uri : OclDelegateUtil.SERVED_URIS) {
			EOperation.Internal.InvocationDelegate.Factory.Registry.INSTANCE.remove(uri);
			EStructuralFeature.Internal.SettingDelegate.Factory.Registry.INSTANCE.remove(uri);
			EValidator.ValidationDelegate.Registry.INSTANCE.remove(uri);
		}
	}

	// --- Warm-Up ---

	/**
	 * Pre-populates caches for the given EPackage, reducing first-access latency.
	 *
	 * <p>This method performs two kinds of warm-up:
	 * <ol>
	 *   <li><b>Property accessor cache:</b> For each non-abstract EClass, creates a
	 *       temporary instance and pre-populates this engine's {@link PropertyAccessorCache}
	 *       for all structural features (LambdaMetafactory accessors for generated models).</li>
	 *   <li><b>Expression parse cache:</b> If an {@link OclExpressionCache} is configured,
	 *       scans all EAnnotations with the Fennec OCL delegate URI and pre-parses
	 *       OCL expressions (derivation, initial, body, pre, post, constraint names).
	 *       Operations with parameters are skipped: the invocation delegate parses their
	 *       expressions with the parameters declared, which is a different cache key. A
	 *       {@code post} is parsed with {@code result} declared, as the delegate does.</li>
	 * </ol>
	 *
	 * <p>Parse errors during warm-up are silently ignored — they will be reported
	 * at evaluation time. This is intentional: warm-up should not prevent application
	 * startup.
	 *
	 * <p>Can be called multiple times for different packages. Thread-safe.
	 *
	 * @param ePackage the EPackage to warm up, must not be {@code null}
	 */
	public void warmUp(EPackage ePackage) {
		Objects.requireNonNull(ePackage, "ePackage must not be null");

		for (EClassifier classifier : ePackage.getEClassifiers()) {
			if (!(classifier instanceof EClass eClass)) {
				continue;
			}

			// 1. Property accessor warm-up (skip abstract classes — no factory instance)
			if (!eClass.isAbstract() && !eClass.isInterface()) {
				try {
					EObject dummy = ePackage.getEFactoryInstance().create(eClass);
					accessorCache.warmUp(dummy);
				} catch (Exception e) {
					// Dynamic or broken classes — skip silently
				}
			}

			// Expression parse warm-up across every served delegate URI.
			if (expressionCache != null) {
				for (String delegateUri : OclDelegateUtil.SERVED_URIS) {
					// 2. Expression parse warm-up (derivation, initial on features)
					for (EStructuralFeature sf : eClass.getEStructuralFeatures()) {
						EAnnotation ann = sf.getEAnnotation(delegateUri);
						if (ann == null) {
							continue;
						}
						for (String key : List.of("derivation", "initial")) {
							String expr = ann.getDetails().get(key);
							if (expr != null) {
								tryParse(expr, eClass, Map.of());
							}
						}
					}

					// 3. Expression parse warm-up (body, pre, post on operations). Only operations
					// without parameters: the invocation delegate parses with the parameters
					// declared, so a parse without them is cached under a key nobody asks for —
					// and, failing, would only fill the failure cache (#420). The key must match
					// the delegate's: body and pre without variables, post with `result`.
					for (EOperation op : eClass.getEOperations()) {
						EAnnotation ann = op.getEAnnotation(delegateUri);
						if (ann == null || !op.getEParameters().isEmpty()) {
							continue;
						}
						for (String key : List.of("body", "pre")) {
							String expr = ann.getDetails().get(key);
							if (expr != null) {
								tryParse(expr, eClass, Map.of());
							}
						}
						String post = ann.getDetails().get("post");
						if (post != null) {
							Map<String, EClassifier> result = new LinkedHashMap<>();
							result.put("result", op.getEType());
							tryParse(post, eClass, result);
						}
					}

					// 4. Expression parse warm-up (constraint expressions on class)
					EAnnotation classAnn = eClass.getEAnnotation(delegateUri);
					if (classAnn != null) {
						for (Map.Entry<String, String> detail : classAnn.getDetails().entrySet()) {
							tryParse(detail.getValue(), eClass, Map.of());
						}
					}
				}
			}
		}
	}

	/**
	 * Attempts to parse an expression with the given variables declared, storing the outcome
	 * in the cache. Silently ignores parse failures.
	 */
	private void tryParse(String expression, EClass contextType, Map<String, EClassifier> variables) {
		try {
			parse(expression, contextType, variables);
		} catch (OclParseException e) {
			// Silently ignore — will be reported at evaluation time
		}
	}

	// --- Internal accessors for subclasses and evaluator ---

	/**
	 * Takes on an operation provider that was not there when the engine was built (#431).
	 *
	 * <p>The seam a container binds a late provider through — in OSGi, the
	 * {@code operationProvider} reference of {@code OclEngineComponent} — next to
	 * {@link #registerCompleteOclDocument(CompleteOclContribution)} for the other reference
	 * that changes while the engine runs.
	 *
	 * <p>Nothing has to be invalidated for this. {@link #getOperationProviders} is consulted
	 * once when an evaluation starts and the evaluator dispatches against that snapshot at
	 * call time, so the next evaluation sees the provider and one already in flight does not
	 * change underneath it.
	 *
	 * <p>The provider is appended, which is what keeps {@link #getOperationProviders} in the
	 * order operations are looked up in: where two providers define the same operation name,
	 * the one added first still answers. For services that means the order they were bound
	 * in, and a provider that goes away and comes back lands at the end.
	 *
	 * @param provider the provider to take on, must not be {@code null}
	 */
	protected void addOperationProvider(OclOperationProvider provider) {
		if(provider == null) {
			LOG.log(Level.WARNING, "OclOperationProvider is null. Nothing will be registered.");
			return;
		}
		configProviders.add(provider);
	}

	/**
	 * Takes an operation provider back out.
	 *
	 * <p>An evaluation that is already running keeps the providers it started with; the next
	 * one no longer sees this one. Unknown providers are ignored, so an unbind that follows
	 * a bind that never happened is harmless.
	 *
	 * @param provider the provider to take out
	 */
	protected void removeOperationProvider(OclOperationProvider provider) {
		configProviders.remove(provider);
	}

	/**
	 * Returns the effective operation providers for a given evaluation.
	 *
	 * <p>Def-providers (from {@link #loadDocument(String)}) and additional providers
	 * (from {@link OclEvaluationOptions#additionalProviders()}) are always active.
	 * Config-registered providers are only active when both
	 * {@code configCustomOpsEnabled} and {@code options.customOperationsEnabled()}
	 * are {@code true}.
	 *
	 * @param options the evaluation options for this evaluation
	 * @return unmodifiable list of active operation providers
	 */
	public List<OclOperationProvider> getOperationProviders(OclEvaluationOptions options) {
		List<OclOperationProvider> result = new ArrayList<>(defProviders);
		result.addAll(options.additionalProviders());
		if (configCustomOpsEnabled && options.customOperationsEnabled()) {
			result.addAll(configProviders);
		}
		return List.copyOf(result);
	}

	/**
	 * Returns the registered Complete OCL contributions.
	 *
	 * @return unmodifiable snapshot of OCL contributions
	 */
	protected Set<CompleteOclContribution> getOclContributions() {
		return Set.copyOf(contributions.keySet());
	}

	/**
	 * Returns the evaluation options used by EMF delegates.
	 *
	 * @return the current delegate options
	 */
	@Override
	public OclEvaluationOptions getDefaultOptions() {
		return defaultOptions;
	}

	public OclEvaluationOptions getDelegateOptions() {
		return delegateOptions;
	}

	/**
	 * Sets the evaluation options used by EMF delegates.
	 *
	 * @param options the delegate options, must not be {@code null}
	 */
	public void setDelegateOptions(OclEvaluationOptions options) {
		this.delegateOptions = Objects.requireNonNull(options, "options must not be null");
	}

	/**
	 * Returns the expression cache, or {@code null} if no cache was configured.
	 *
	 * @return the expression cache, or {@code null}
	 */
	public OclExpressionCache getExpressionCache() {
		return expressionCache;
	}

	/**
	 * Builds {@link OclEvaluationOptions} from the given {@link OclConfiguration}.
	 */
	private static OclEvaluationOptions toDefaultOptions(OclConfiguration config) {
		Duration timeout = config.timeoutMs() > 0 ? Duration.ofMillis(config.timeoutMs()) : null;
		return new OclEvaluationOptions(
				config.nullHandling(),
				config.errorRecovery(),
				config.maxDepth(),
				timeout,
				config.maxCollectionSize(),
				config.maxClosureIterations(),
				config.maxRegexLength(),
				config.maxStringLength(),
				config.customOperationsEnabled(),
				List.of(),
				config.useEMFTypes(),
				config.specStrict(),
				false);
	}

	/**
	 * Narrows the evaluation result for the caller: Long values that fit
	 * in {@code int} are returned as {@link Integer}. Collection elements
	 * are narrowed recursively.
	 *
	 * <p>Internally the engine uses {@code Long} for all integer arithmetic.
	 * This method aligns the return type with what EMF users expect: EInt
	 * features return {@code Integer}, and OCL integer literals that fit
	 * in 32 bits are also returned as {@code Integer}.
	 */
	private static Object narrowResult(Object value) {
		if (value instanceof OclUnlimitedNatural) {
			return value; // preserve * sentinel as-is
		}
		if (value instanceof Long l) {
			if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
				return l.intValue();
			}
			return value;
		}
		// A Real is exact inside the evaluation (#322) and leaves the engine as the Double EMF
		// users expect; an Integer beyond 64 bits stays a BigInteger
		if (value instanceof BigDecimal decimal) {
			return decimal.doubleValue();
		}
		if (value instanceof OclBag<?> bag) {
			OclBag<Object> narrowed = new OclBag<>();
			for (Object elem : bag) {
				narrowed.add(narrowResult(elem));
			}
			return narrowed;
		}
		if (value instanceof OclOrderedSet<?> oset) {
			OclOrderedSet<Object> narrowed = new OclOrderedSet<>();
			for (Object elem : oset) {
				narrowed.add(narrowResult(elem));
			}
			return narrowed;
		}
		if (value instanceof List<?> list) {
			List<Object> narrowed = new ArrayList<>(list.size());
			for (Object elem : list) {
				narrowed.add(narrowResult(elem));
			}
			return narrowed;
		}
		if (value instanceof OclSet<?> set) {
			OclSet<Object> narrowed = new OclSet<>();
			for (Object elem : set) {
				narrowed.add(narrowResult(elem));
			}
			return narrowed;
		}
		if (value instanceof Collection<?> coll) {
			List<Object> narrowed = new ArrayList<>(coll.size());
			for (Object elem : coll) {
				narrowed.add(narrowResult(elem));
			}
			return narrowed;
		}
		if (value instanceof Map<?, ?> map) {
			Map<Object, Object> narrowed = new LinkedHashMap<>(map.size());
			for (Map.Entry<?, ?> entry : map.entrySet()) {
				narrowed.put(narrowResult(entry.getKey()), narrowResult(entry.getValue()));
			}
			return narrowed;
		}
		return value;
	}

	/**
	 * Wraps the top-level result as an EMF collection type if applicable.
	 * Used when {@link OclEvaluationOptions#useEMFTypes()} is {@code true} —
	 * top-level {@link Collection} becomes an unmodifiable {@link EList} and
	 * top-level {@link Map} becomes an unmodifiable {@link EMap}. Nested
	 * collections inside the result are left untouched; non-collection values
	 * pass through. See <a href="https://github.com/eclipse-fennec/emf.m2x/issues/4">issue #4</a>.
	 */
	private static Object wrapTopLevelAsEMF(Object value) {
		if (value == null || value instanceof EList<?> || value instanceof EMap<?, ?>) {
			return value;
		}
		if (value instanceof Map<?, ?> map) {
			BasicEMap<Object, Object> emap = new BasicEMap<>();
			for (Map.Entry<?, ?> entry : map.entrySet()) {
				emap.put(entry.getKey(), entry.getValue());
			}
			return ECollections.unmodifiableEMap(emap);
		}
		if (value instanceof Collection<?> col) {
			return ECollections.unmodifiableEList(new BasicEList<>(col));
		}
		return value;
	}
}
