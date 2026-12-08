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
package org.eclipse.fennec.m2x.qvto.parser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.eclipse.emf.ecore.EAnnotation;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fennec.m2x.model.imperativeocl.BreakExp;
import org.eclipse.fennec.m2x.model.imperativeocl.ContinueExp;
import org.eclipse.fennec.m2x.model.imperativeocl.ImperativeLoopExp;
import org.eclipse.fennec.m2x.model.imperativeocl.WhileExp;
import org.eclipse.fennec.m2x.model.qvtoperational.ContextualProperty;
import org.eclipse.fennec.m2x.model.qvtoperational.EntryOperation;
import org.eclipse.fennec.m2x.model.qvtoperational.ImperativeOperation;
import org.eclipse.fennec.m2x.model.qvtoperational.ImportKind;
import org.eclipse.fennec.m2x.model.qvtoperational.MappingBody;
import org.eclipse.fennec.m2x.model.qvtoperational.MappingOperation;
import org.eclipse.fennec.m2x.model.qvtoperational.Module;
import org.eclipse.fennec.m2x.model.qvtoperational.ModuleImport;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.model.qvtoperational.VarParameter;
import org.eclipse.fennec.m2x.ocl.api.ParseDiagnostic;
import org.eclipse.fennec.m2x.ocl.api.SourcePosition;
import org.eclipse.fennec.m2x.ocl.parser.typing.OclTypeRules;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;

/**
 * Entry point for QVT-O parsing. Parses QVT-O transformation source text into
 * an EMF AST rooted at {@link OperationalTransformation}.
 *
 * <p>This class is designed for direct instantiation as a plain Java object (OSGi-optional).
 * The {@code QvtoEngine} implementation uses this class to parse transformation sources.
 *
 * <pre>
 * QvtoParserSupport parser = new QvtoParserSupport();
 * OperationalTransformation t = parser.parse(source, "MyTransformation");
 * </pre>
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
public class QvtoParserSupport {

	static {
		// Ecore registers itself in the global registry when its package class initializes,
		// and nothing guarantees that happened before the first parse: a plain-JVM caller
		// whose first EMF call is `modeltype ECORE uses ecore('…')` would otherwise be told
		// the metamodel cannot be resolved. Touching it here makes the parser self-sufficient.
		EcorePackage.eINSTANCE.getNsURI();
	}


	/**
	 * Where every expression node this support parsed stood, across all units.
	 *
	 * <p>One map rather than one per transformation: node identities are unique, so a merged map
	 * is unambiguous — and it is what an evaluation needs, because a transformation that imports
	 * others evaluates their nodes too. Each entry names the unit it came from (#116).
	 */
	private final Map<EObject, SourcePosition> nodePositions =
			Collections.synchronizedMap(new IdentityHashMap<>());

	/**
	 * What a unit that extends another could not resolve, kept for the link to decide (#477).
	 *
	 * <p>A transformation's bases are stubs while it parses, so the properties they declare are
	 * not yet in hand. Reporting then would reject correct code; forgetting would lose the check
	 * {@link #unknownProperties} is. {@link #unresolvedAfterLink} asks again with the bases in
	 * place.
	 */
	private final Map<OperationalTransformation, List<QvtoExpressionBuilder.UnknownProperty>>
			deferredProperties = new IdentityHashMap<>();

	/**
	 * Type names a unit that extends another could not resolve, kept for the link (#484).
	 *
	 * <p>An {@code intermediate class} of a base is a type of the extending unit (§8.2.1.4), and
	 * the base is a stub while that unit parses, so the name is answered by
	 * {@link #unresolvedAfterLink} — which also points what named it at the class it found.
	 */
	private final Map<OperationalTransformation, List<QvtoExpressionBuilder.UnresolvedType>>
			deferredTypes = new IdentityHashMap<>();

	/**
	 * EAnnotation source used to mark stub modules that need link-time resolution.
	 * Inline-defined modules (parsed in the same compilation unit) do NOT carry this
	 * annotation, allowing the linker to distinguish stubs from forward declarations.
	 */
	public static final String LINKER_STUB_ANNOTATION = QvtoUnitBuilder.LINKER_STUB_ANNOTATION;

	/**
	 * Parses a QVT-O transformation source using the given package registry
	 * for metamodel resolution.
	 *
	 * <p>The registry is always explicit here: the fallback to
	 * {@link EPackage.Registry#INSTANCE} belongs to
	 * {@code QvtoConfiguration.packageRegistry()} and is applied there, once (D42).
	 *
	 * @param source the QVT-O source text
	 * @param unitName the name of the compilation unit (for error messages)
	 * @param registry the package registry for metamodel lookup
	 * @return the parsed transformation AST
	 * @throws QvtoParseException if the source contains syntax errors
	 */
	public OperationalTransformation parse(String source, String unitName,
			EPackage.Registry registry) throws QvtoParseException {
		Objects.requireNonNull(source, "source must not be null");
		Objects.requireNonNull(unitName, "unitName must not be null");
		Objects.requireNonNull(registry, "registry must not be null");

		QvtOParser parser = createParser(source);
		QvtoErrorListener errorListener = configureErrorHandling(parser);

		QvtOParser.CompilationUnitEntryContext tree = parser.compilationUnitEntry();

		checkErrors(errorListener, unitName);

		QvtoUnitBuilder builder = new QvtoUnitBuilder(registry);
		OperationalTransformation result = builder.visitCompilationUnitEntry(tree);
		List<Resource.Diagnostic> diagnostics = new ArrayList<>(builder.getDiagnostics());
		diagnostics.addAll(misplacedLoopControl(result, builder.getNodePositions()));
		diagnostics.addAll(illFormedOperations(result));
		diagnostics.addAll(unknownProperties(result, builder.getUnknownProperties()));
		diagnostics.addAll(unresolvedTypes(result, builder.getUnresolvedTypes()));
		checkResolutionErrors(diagnostics);

		// Kept with the transformation rather than returned: the parse signature is API, and the
		// positions are only interesting to whoever evaluates this transformation later (#116).
		// The unit is stamped here because with imports a bare line names the wrong file.
		builder.getNodePositions().forEach((node, position) ->
				nodePositions.put(node, position.inUnit(unitName)));

		// Ensure the transformation has a name
		if (result.getName() == null || "_unnamed".equals(result.getName())) {
			result.setName(unitName);
		}

		recordWarnings(result, builder.getWarnings(), unitName);

		return result;
	}

	/**
	 * The properties no type of the finished unit declares (#430).
	 *
	 * <p>Checked here rather than where the expression was built, because a unit adds features to
	 * its classes after the expressions that read them: an {@code intermediate property} is kept
	 * beside the transformation and resolved by name at run time, and an opposite is added once
	 * every intermediate class exists. Only a name that is still nowhere once the whole unit
	 * stands is a mistake.
	 *
	 * @param unit the finished transformation
	 * @param candidates what resolved nowhere while the expressions were built
	 * @return one diagnostic per name that is still unknown
	 */
	private List<Resource.Diagnostic> unknownProperties(OperationalTransformation unit,
			List<QvtoExpressionBuilder.UnknownProperty> candidates) {
		List<QvtoExpressionBuilder.UnknownProperty> unexplained = new ArrayList<>();
		for (QvtoExpressionBuilder.UnknownProperty candidate : candidates) {
			if (candidate.owner().getEStructuralFeature(candidate.name()) == null
					&& !isIntermediateProperty(unit, candidate)) {
				unexplained.add(candidate);
			}
		}
		// §8.2.1.4: what a base declares, the unit that extends it declares too — and the base is
		// a stub until the link. Asking now would reject an inherited intermediate property, so
		// the question waits for the link (#477).
		if (!unexplained.isEmpty() && extendsAModule(unit)) {
			deferredProperties.put(unit, unexplained);
			return List.of();
		}
		return unexplained.stream().map(QvtoParserSupport::unknownProperty)
				.map(Resource.Diagnostic.class::cast).toList();
	}

	/**
	 * Asks again, with the imports resolved, what the parse could not decide.
	 *
	 * <p>Called by the linker once the bases of the unit stand, so that an intermediate property
	 * of an extended module counts as declared and a name that is still nowhere is reported at
	 * the place it was written (#477).
	 *
	 * @param unit the linked transformation
	 * @return one diagnostic per name no visible type declares; empty when the parse deferred
	 *         nothing, or when this support did not parse this unit
	 */
	public List<Resource.Diagnostic> unresolvedAfterLink(OperationalTransformation unit) {
		// The types first: a property was looked up in the stand-in for a type the parse could
		// not place, and the class it stands for is the one that has to answer for it.
		TypeBindings types = bindDeferredTypes(unit);
		List<Resource.Diagnostic> unresolved = new ArrayList<>();
		// A name still nowhere is an error only when there is nothing left to wait for. Compiling
		// with `pin` or `rebind` leaves the bases unbound on purpose, and the name is answered
		// when the unit is prepared and the binder has them (#484).
		if (!types.unbound().isEmpty() && basesAreBound(unit)) {
			types.unbound().forEach(name -> unresolved.add(unknownType(unit, name)));
		}
		unresolved.addAll(unresolvedProperties(unit, types.bound()));
		return unresolved;
	}

	private List<Resource.Diagnostic> unresolvedProperties(OperationalTransformation unit,
			Map<EClass, EClass> bound) {
		// Kept, not taken: a transformation may be linked more than once, and a name that is
		// still nowhere has to be reported every time, not only the first.
		List<QvtoExpressionBuilder.UnknownProperty> deferred = deferredProperties.get(unit);
		if (deferred == null) {
			return List.of();
		}
		return deferred.stream()
				.filter(candidate -> !waitingForABase(candidate.owner(), bound))
				.filter(candidate -> !declares(bound.getOrDefault(candidate.owner(), candidate.owner()),
						candidate.name()))
				.filter(candidate -> !isIntermediateProperty(unit, candidate))
				.map(QvtoParserSupport::unknownProperty).map(Resource.Diagnostic.class::cast).toList();
	}

	/**
	 * Whether the property was looked up in a stand-in no base has answered for yet: an empty
	 * class declares nothing, and saying so would report every property of a type that is still
	 * waiting for its base (#484).
	 */
	private static boolean waitingForABase(EClass owner, Map<EClass, EClass> bound) {
		return !bound.containsKey(owner)
				&& owner.getEAnnotation(QvtoUnitBuilder.DEFERRED_TYPE_ANNOTATION) != null;
	}

	/** Whether the class the name was looked up in declares it, once that class is known. */
	private static boolean declares(EClass owner, String name) {
		return owner.getEStructuralFeature(name) != null;
	}

	/** The diagnostic the parse prepared for that name, or one without a position for a unit it did not parse. */
	private Resource.Diagnostic unknownType(OperationalTransformation unit, String name) {
		List<QvtoExpressionBuilder.UnresolvedType> deferred = deferredTypes.get(unit);
		if (deferred != null) {
			for (QvtoExpressionBuilder.UnresolvedType candidate : deferred) {
				if (candidate.name().equals(name)) {
					return candidate.diagnostic();
				}
			}
		}
		return new ParseDiagnostic("Unknown type (" + name + ")",
				ParseDiagnostic.UNKNOWN_POSITION, ParseDiagnostic.UNKNOWN_POSITION);
	}

	/** Whether every module this unit extends, and every module those extend, is resolved. */
	private static boolean basesAreBound(Module module) {
		for (ModuleImport imp : module.getModuleImport()) {
			if (imp.getKind() != ImportKind.EXTENSION) {
				continue;
			}
			Module base = imp.getImportedModule();
			if (base == null || base.getEAnnotation(LINKER_STUB_ANNOTATION) != null
					|| !basesAreBound(base)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Points the expressions that named a type the parse could not place at the intermediate class
	 * the modules this unit extends declare (§8.2.1.4, #484).
	 *
	 * <p>Called by the linker and the compiler through {@link #unresolvedAfterLink}, and by the
	 * unit binder once a prepared unit has its dependencies: a unit compiled with {@code pin} or
	 * {@code rebind} keeps the stand-in, because binding it would point the stored document at a
	 * module it does not carry. The stand-ins are marked in the document itself, so a unit this
	 * support never parsed is bound just as well. Binding what is already bound does nothing.
	 *
	 * @param unit the unit, must not be {@code null}
	 * @return what each stand-in was bound to, and the names no visible intermediate class carries
	 */
	public static TypeBindings bindDeferredTypes(OperationalTransformation unit) {
		Objects.requireNonNull(unit, "unit must not be null");
		List<EClass> visible = visibleIntermediateClasses(unit);
		Map<EClass, EClass> bound = new IdentityHashMap<>();
		Set<String> unbound = new LinkedHashSet<>();
		Set<EObject> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		Deque<EObject> queue = new ArrayDeque<>();
		queue.add(unit);
		while (!queue.isEmpty()) {
			EObject next = queue.remove();
			if (!seen.add(next)) {
				continue;
			}
			for (EReference reference : next.eClass().getEAllReferences()) {
				if (next.eIsSet(reference)) {
					bindIn(next, reference, visible, bound, unbound, queue);
				}
			}
		}
		return new TypeBindings(bound, unbound);
	}

	private static void bindIn(EObject owner, EReference reference, List<EClass> visible,
			Map<EClass, EClass> bound, Set<String> unbound, Deque<EObject> queue) {
		if (!reference.isMany()) {
			EClass resolved = standsFor(owner.eGet(reference), visible, bound, unbound);
			if (resolved != null) {
				owner.eSet(reference, resolved);
			} else if (owner.eGet(reference) instanceof EObject target && entered(reference, target)) {
				queue.add(target);
			}
			return;
		}
		@SuppressWarnings("unchecked")
		List<EObject> values = (List<EObject>) owner.eGet(reference);
		for (int i = 0; i < values.size(); i++) {
			EClass resolved = standsFor(values.get(i), visible, bound, unbound);
			if (resolved != null) {
				values.set(i, resolved);
			} else if (values.get(i) != null && entered(reference, values.get(i))) {
				queue.add(values.get(i));
			}
		}
	}

	/**
	 * The class a value stands for, if the value is a stand-in a visible intermediate class
	 * answers for. A stand-in no class answers for is left where it is and its name noted.
	 */
	private static EClass standsFor(Object value, List<EClass> visible,
			Map<EClass, EClass> bound, Set<String> unbound) {
		if (!(value instanceof EClass placeholder)
				|| placeholder.getEAnnotation(QvtoUnitBuilder.DEFERRED_TYPE_ANNOTATION) == null) {
			return null;
		}
		EClass already = bound.get(placeholder);
		if (already != null) {
			return already;
		}
		for (EClass candidate : visible) {
			if (candidate.getName().equals(placeholder.getName())) {
				bound.put(placeholder, candidate);
				return candidate;
			}
		}
		unbound.add(placeholder.getName());
		return null;
	}

	/**
	 * What the unit holds, and what hangs off it belonging to no one else: a type expression such
	 * as {@code Sequence(Tmp)} is made while the unit parses and is reached by reference, so a
	 * stand-in can sit inside one. A metamodel classifier is contained by its package, and is not
	 * entered.
	 */
	private static boolean entered(EReference reference, EObject target) {
		return reference.isContainment() || (target.eContainer() == null && target.eResource() == null);
	}

	/**
	 * What {@link #bindDeferredTypes} did.
	 *
	 * @param bound each stand-in that was replaced, and the class that replaced it
	 * @param unbound the names no visible intermediate class carries
	 */
	public record TypeBindings(Map<EClass, EClass> bound, Set<String> unbound) {}

	/**
	 * §8.2.1.4: what a base declares, the unit that extends it declares too — and the base is a
	 * stub until the link, so its intermediate classes are not in hand. Reporting now would
	 * reject correct code, so a unit with a base defers the question (#484).
	 */
	private List<Resource.Diagnostic> unresolvedTypes(OperationalTransformation unit,
			List<QvtoExpressionBuilder.UnresolvedType> candidates) {
		if (candidates.isEmpty()) {
			return List.of();
		}
		if (extendsAModule(unit)) {
			deferredTypes.put(unit, List.copyOf(candidates));
			return List.of();
		}
		return candidates.stream().map(QvtoExpressionBuilder.UnresolvedType::diagnostic).toList();
	}

	private static ParseDiagnostic unknownProperty(QvtoExpressionBuilder.UnknownProperty candidate) {
		return new ParseDiagnostic("Unknown property ("
				+ candidate.owner().getName() + "::" + candidate.name() + ")",
				candidate.line(), candidate.column());
	}

	/** Whether the unit extends anything, so that a base may yet explain an unresolved name. */
	private static boolean extendsAModule(OperationalTransformation unit) {
		return unit.getModuleImport().stream().anyMatch(imp -> imp.getKind() == ImportKind.EXTENSION);
	}

	/**
	 * Whether the name is an intermediate property of that type, declared by the unit or by a
	 * module it extends (§8.1.10, §8.2.1.4).
	 */
	private static boolean isIntermediateProperty(OperationalTransformation unit,
			QvtoExpressionBuilder.UnknownProperty candidate) {
		for (EStructuralFeature feature : visibleIntermediateProperties(unit)) {
			if (feature instanceof ContextualProperty property
					&& candidate.name().equals(property.getName())
					&& (property.getContext() == null
							|| property.getContext().isSuperTypeOf(candidate.owner()))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The intermediate properties a transformation can see: its own, and those of every module it
	 * extends.
	 *
	 * <p>§8.2.1.4: with extension semantics "importing the module is identical to defining the
	 * imported operations and types of the imported module in the importing module". Transitive,
	 * because what a base inherits it also defines. The base may be a library, whose declarations
	 * the parse parks on the module. Extension only — with access semantics "the definitions of
	 * the imported module are not inherited by the importing module" (#477).
	 *
	 * @param unit the transformation, must not be {@code null}
	 * @return the properties, the unit's own first
	 */
	public static List<EStructuralFeature> visibleIntermediateProperties(OperationalTransformation unit) {
		List<EStructuralFeature> properties = new ArrayList<>();
		collectInherited(Objects.requireNonNull(unit, "unit must not be null"),
				Collections.newSetFromMap(new IdentityHashMap<>()), properties, null);
		return properties;
	}

	/**
	 * The intermediate classes a transformation can see, by the rule of
	 * {@link #visibleIntermediateProperties}.
	 *
	 * <p>An inherited class is collected here but does not yet resolve as a type name: that is
	 * decided while the importing unit parses, when the base is still a stub (#484).
	 *
	 * @param unit the transformation, must not be {@code null}
	 * @return the classes, the unit's own first
	 */
	public static List<EClass> visibleIntermediateClasses(OperationalTransformation unit) {
		List<EClass> classes = new ArrayList<>();
		collectInherited(Objects.requireNonNull(unit, "unit must not be null"),
				Collections.newSetFromMap(new IdentityHashMap<>()), null, classes);
		return classes;
	}

	private static void collectInherited(Module module, Set<Module> seen,
			List<EStructuralFeature> properties, List<EClass> classes) {
		if (!seen.add(module)) {
			return;
		}
		if (module instanceof OperationalTransformation ot) {
			if (properties != null) {
				properties.addAll(ot.getIntermediateProperty());
			}
			if (classes != null) {
				classes.addAll(ot.getIntermediateClass());
			}
		} else {
			// §8.4 lets a library body declare intermediate data, §8.2.1.1 gives Library nowhere
			// to hold it; the parse parks it on the module instead (#477)
			EAnnotation parked = module.getEAnnotation(QvtoUnitBuilder.MODULE_INTERMEDIATE_ANNOTATION);
			if (parked != null) {
				if (properties != null) {
					parked.getContents().stream().filter(EStructuralFeature.class::isInstance)
							.map(EStructuralFeature.class::cast).forEach(properties::add);
				}
				if (classes != null) {
					parked.getReferences().stream().filter(EClass.class::isInstance)
							.map(EClass.class::cast).forEach(classes::add);
				}
			}
		}
		for (ModuleImport imp : module.getModuleImport()) {
			if (imp.getKind() == ImportKind.EXTENSION && imp.getImportedModule() != null) {
				collectInherited(imp.getImportedModule(), seen, properties, classes);
			}
		}
	}

	/**
	 * Annotation on a parsed transformation carrying the warnings of its parse — the parse has
	 * no channel for them, so a run reports them (#430).
	 */
	public static final String WARNINGS_ANNOTATION = "qvto.warnings";

	/**
	 * Annotation on a configuration property carrying the initial value it declares, as its
	 * single content: the value the transformation runs with when the execution context
	 * supplies none (§8.4.7, #443).
	 */
	public static final String CONFIG_INIT_ANNOTATION = "qvto.config.init";

	/** Stamps each warning with the unit, which the builders do not know, and keeps them. */
	private static void recordWarnings(OperationalTransformation transformation,
			List<Resource.Diagnostic> warnings, String unitName) {
		if (warnings.isEmpty()) {
			return;
		}
		EAnnotation annotation = EcoreFactory.eINSTANCE.createEAnnotation();
		annotation.setSource(WARNINGS_ANNOTATION);
		for (int i = 0; i < warnings.size(); i++) {
			Resource.Diagnostic warning = warnings.get(i);
			annotation.getDetails().put(String.valueOf(i),
					new SourcePosition(unitName, warning.getLine(), warning.getColumn())
							+ ": " + warning.getMessage());
		}
		transformation.getEAnnotations().add(annotation);
	}

	/**
	 * Where a node stood, for a diagnostic that knows the node and not the place.
	 *
	 * <p>Walks up the containment chain: ANTLR dispatches to the generated visit method for each
	 * rule, so only the node a visit was entered for is recorded, while a diagnostic is usually
	 * about an inner one. The enclosing expression's position is the honest answer for it — the
	 * expression rather than the exact token.
	 *
	 * @param node the expression node, may be {@code null}
	 * @return the position, or {@code null} when this support parsed no node in that chain
	 */
	public SourcePosition positionOf(EObject node) {
		for (EObject current = node; current != null; current = current.eContainer()) {
			SourcePosition position = nodePositions.get(current);
			if (position != null) {
				return position;
			}
		}
		return null;
	}

	/**
	 * Forgets the recorded positions, for a caller that drops what it parsed.
	 */
	public void clearNodePositions() {
		nodePositions.clear();
	}

	private QvtOParser createParser(String input) {
		QvtOLexer lexer = new QvtOLexer(CharStreams.fromString(input));
		CommonTokenStream tokens = new CommonTokenStream(lexer);
		return new QvtOParser(tokens);
	}

	private QvtoErrorListener configureErrorHandling(QvtOParser parser) {
		QvtoErrorListener errorListener = new QvtoErrorListener();

		parser.removeErrorListeners();
		parser.addErrorListener(errorListener);

		QvtOLexer lexer = (QvtOLexer) parser.getTokenStream().getTokenSource();
		lexer.removeErrorListeners();
		lexer.addErrorListener(errorListener);

		return errorListener;
	}

	/**
	 * Rejects a unit whose metamodels could not be resolved (#66).
	 *
	 * <p>Collected rather than thrown on first sight, so a transformation declaring
	 * several unknown metamodels reports all of them at once — the contract syntax
	 * errors already have.
	 *
	 * @param diagnostics the diagnostics collected while building
	 * @throws QvtoParseException if any were collected
	 */
	/**
	 * QVT v1.3 §8.2.2.17/§8.2.2.18: break and continue act on the innermost loop — a while,
	 * forEach or imperative iterate expression. One without a loop around it within its own
	 * operation has no loop to act on; at run time it used to leave the operation and stop the
	 * caller's loop, or escape execute() (#338).
	 */
	private static List<Resource.Diagnostic> misplacedLoopControl(OperationalTransformation transformation,
			Map<EObject, SourcePosition> positions) {
		List<Resource.Diagnostic> misplaced = new ArrayList<>();
		transformation.eAllContents().forEachRemaining(node -> {
			if (!(node instanceof BreakExp) && !(node instanceof ContinueExp)) {
				return;
			}
			for (EObject container = node.eContainer(); container != null; container = container.eContainer()) {
				if (container instanceof WhileExp || container instanceof ImperativeLoopExp) {
					return;
				}
				if (container instanceof ImperativeOperation) {
					break;
				}
			}
			SourcePosition position = positions.get(node);
			misplaced.add(new ParseDiagnostic((node instanceof BreakExp ? "break" : "continue")
					+ " outside of a loop (while, forEach or an imperative iterate expression)",
					position != null ? position.line() : ParseDiagnostic.UNKNOWN_POSITION,
					position != null ? position.column() : ParseDiagnostic.UNKNOWN_POSITION));
		});
		return misplaced;
	}

	/** Annotation source for the qualifiers the metamodel has no feature for (#347). */
	static final String QUALIFIER_ANNOTATION = "http://www.eclipse.org/fennec/m2x/qvto/qualifier";

	/**
	 * The well-formedness rules of the operations a parser can check (#347): "no more than an
	 * entry operation", which "has no parameters" (§8.2.1.11), and none in an abstract
	 * transformation (§8.2.1.1); a mapping with disjuncts has no body (§8.2.1.15:
	 * disjunct->notEmpty() implies body = null); no two contextual operations of one name,
	 * context and parameter types (§8.2.1.10). Each passed silently before — the first main
	 * won, a disjunct's body was ignored.
	 */
	private static List<Resource.Diagnostic> illFormedOperations(OperationalTransformation transformation) {
		List<Resource.Diagnostic> problems = new ArrayList<>();
		List<ImperativeOperation> operations = new ArrayList<>();
		for (EClassifier classifier : transformation.getEClassifiers()) {
			if (classifier instanceof EClass moduleClass) {
				for (EOperation operation : moduleClass.getEOperations()) {
					if (operation instanceof ImperativeOperation imperative) {
						operations.add(imperative);
					}
				}
			}
		}
		List<EntryOperation> entries = operations.stream()
				.filter(EntryOperation.class::isInstance).map(EntryOperation.class::cast).toList();
		if (entries.size() > 1) {
			problems.add(problem("more than one entry operation: a transformation has at most one main (§8.2.1.11)"));
		}
		for (EntryOperation entry : entries) {
			if (entry.getEParameters().stream().anyMatch(p -> !entry.getResult().contains(p))) {
				problems.add(problem("the entry operation has no parameters (§8.2.1.11)"));
			}
		}
		if (!entries.isEmpty() && "true".equals(EcoreUtil.getAnnotation(transformation, QUALIFIER_ANNOTATION, "abstract"))) {
			problems.add(problem("an abstract transformation defines no entry operation (§8.2.1.1)"));
		}
		Set<String> signatures = new HashSet<>();
		for (ImperativeOperation operation : operations) {
			if (operation instanceof MappingOperation mapping && !mapping.getDisjunct().isEmpty() && hasBody(mapping)) {
				problems.add(problem("mapping '" + mapping.getName()
						+ "' has disjuncts and a body: a disjunction has no body (§8.2.1.15)"));
			}
			if (operation instanceof MappingOperation mapping) {
				illFormedDisjuncts(mapping, problems);
			}
			// §8.2.1.10 constrains contextual operations by name and context, and §8.4.8.1 has
			// more than one result of a resolution be erroneous: a module-level helper declared
			// twice is a call with two equally good answers, of which the first silently won.
			// Eclipse QVTo answers a non-contextual operation with the module's own context
			// type (defineImperativeOperation) and reports the collision the same way (#501).
			if (!(operation instanceof EntryOperation) && !signatures.add(signature(operation))) {
				problems.add(problem("operation '" + operation.getName() + "' is defined twice "
						+ (operation.getContext() != null
								? "for " + typeName(operation.getContext().getEType())
								: "in the module")
						+ " with the same parameters (§8.2.1.10)"));
			}
		}
		return problems;
	}

	/**
	 * §8.1.14.1: "The number of candidate and disjuncting parameter types must be the same", and
	 * "the candidate return type must be covariant, that is the same as, or derived from that of,
	 * the disjuncting return type" (#347, #378). The parameter types themselves may be super- or
	 * subtypes: they are what selects a candidate.
	 */
	private static void illFormedDisjuncts(MappingOperation mapping, List<Resource.Diagnostic> problems) {
		int parameters = parameterCount(mapping);
		EClassifier result = mapping.getResult().size() == 1 ? mapping.getResult().get(0).getEType() : null;
		for (MappingOperation candidate : mapping.getDisjunct()) {
			if (parameterCount(candidate) != parameters) {
				problems.add(problem("mapping '" + candidate.getName() + "' has " + parameterCount(candidate)
						+ " parameter(s), but the disjunction '" + mapping.getName() + "' it is a candidate of has "
						+ parameters + " (§8.1.14.1)"));
			}
			EClassifier candidateResult = candidate.getResult().size() == 1 ? candidate.getResult().get(0).getEType()
					: null;
			if (!OclTypeRules.conformsTo(candidateResult, result)) {
				problems.add(problem("mapping '" + candidate.getName() + "' returns a "
						+ OclTypeRules.nameOf(candidateResult) + ", which is no " + OclTypeRules.nameOf(result)
						+ " as the disjunction '" + mapping.getName() + "' returns: a candidate's result is covariant (§8.1.14.1)"));
			}
		}
	}

	/** The parameters of an operation, without its results. */
	private static int parameterCount(ImperativeOperation operation) {
		return (int) operation.getEParameters().stream().filter(p -> !operation.getResult().contains(p)).count();
	}

	private static boolean hasBody(MappingOperation mapping) {
		return mapping.getBody() instanceof MappingBody body
				&& !(body.getInitSection().isEmpty() && body.getContent().isEmpty() && body.getEndSection().isEmpty());
	}

	/**
	 * Name, context type and parameter types — what tells two operations of one module apart.
	 * An operation with no context belongs to the module itself, which is one context more
	 * (§8.2.1.10, #501).
	 */
	private static String signature(ImperativeOperation operation) {
		StringBuilder signature = new StringBuilder(operation.eClass().getName()).append(' ')
				.append(operation.getName()).append('@')
				.append(operation.getContext() != null
						? typeName(operation.getContext().getEType()) : "<module>");
		for (Object param : operation.getEParameters()) {
			if (param instanceof VarParameter vp && !operation.getResult().contains(vp)) {
				signature.append(',').append(typeName(vp.getEType()));
			}
		}
		return signature.toString();
	}

	private static String typeName(EClassifier type) {
		if (type == null) {
			return "?";
		}
		return type.getEPackage() != null ? type.getEPackage().getNsURI() + "#" + type.getName() : type.getName();
	}

	private static Resource.Diagnostic problem(String message) {
		return new ParseDiagnostic(message, ParseDiagnostic.UNKNOWN_POSITION, ParseDiagnostic.UNKNOWN_POSITION);
	}

	private void checkResolutionErrors(List<Resource.Diagnostic> diagnostics)
			throws QvtoParseException {
		if (!diagnostics.isEmpty()) {
			throw new QvtoParseException("QVT-O resolution error: "
					+ diagnostics.get(0).getMessage(), List.copyOf(diagnostics));
		}
	}

	private void checkErrors(QvtoErrorListener errorListener, String unitName)
			throws QvtoParseException {
		if (errorListener.hasErrors()) {
			List<Resource.Diagnostic> errors = errorListener.getErrors();
			String message = "QVT-O parse error in '" + unitName + "': "
					+ errors.get(0).getMessage();
			throw new QvtoParseException(message, errors);
		}
	}
}
