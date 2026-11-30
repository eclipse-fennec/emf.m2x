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
package org.eclipse.fennec.m2x.qvto.engine.internal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.EParameter;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.fennec.m2x.model.imperativeocl.TransformationInstantiationExp;
import org.eclipse.fennec.m2x.model.qvtoperational.BlackboxOperationDescriptor;
import org.eclipse.fennec.m2x.model.qvtoperational.Helper;
import org.eclipse.fennec.m2x.model.qvtoperational.ImperativeOperation;
import org.eclipse.fennec.m2x.model.qvtoperational.ImportKind;
import org.eclipse.fennec.m2x.model.qvtoperational.Library;
import org.eclipse.fennec.m2x.model.qvtoperational.Module;
import org.eclipse.fennec.m2x.model.qvtoperational.ModuleImport;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.model.qvtoperational.QvtOperationalFactory;
import org.eclipse.fennec.m2x.model.qvtoperational.VarParameter;
import org.eclipse.fennec.m2x.ocl.api.LinkDiagnostics;
import org.eclipse.fennec.m2x.ocl.parser.typing.OclTypeRules;
import org.eclipse.fennec.m2x.qvto.api.QvtoBlackboxLibrary;
import org.eclipse.fennec.m2x.qvto.api.QvtoBlackboxRegistry;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;
import org.eclipse.fennec.m2x.qvto.api.QvtoUnit;
import org.eclipse.fennec.m2x.qvto.api.QvtoUnitResolver;
import org.eclipse.fennec.m2x.qvto.parser.QvtoParserSupport;
import org.eclipse.fennec.m2x.unit.api.UnitResolutionException;
import org.eclipse.fennec.m2x.unit.resolve.ResolutionPolicy;

/**
 * Resolves stub modules created by the parser into fully parsed modules
 * by consulting registered {@link QvtoUnitResolver}s and optionally a
 * {@link QvtoBlackboxRegistry}.
 *
 * <p>The parser creates stub {@code Library} objects with only the qualified name set
 * for each {@code access} or {@code extends} import. This linker replaces those stubs
 * with real parsed modules before execution.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
public class QvtoLinker {

	private static final QvtOperationalFactory QVTO = QvtOperationalFactory.eINSTANCE;

	private final QvtoLinkPolicy policy;

	/** Blackbox modules resolved during this link, to hold {@code policy.maxBlackboxLibraries()}. */
	private final Set<String> resolvedBlackboxModules = new HashSet<>();
	private QvtoReferencedUnits referencedUnits;

	/**
	 * Creates a linker that resolves under the given policy.
	 *
	 * @param policy what this link may reach, and how far, must not be {@code null}
	 */
	public QvtoLinker(QvtoLinkPolicy policy) {
		this.policy = Objects.requireNonNull(policy, "policy must not be null");
	}

	/**
	 * Links all unresolved module imports in the given transformation.
	 * Recursively resolves imports of imported modules.
	 *
	 * <p>Every import that cannot be resolved is reported, each as a diagnostic at its
	 * declaration, in one exception after all of them were tried (#264).
	 *
	 * @param transformation the transformation whose imports to resolve
	 * @throws QvtoParseException if a required import cannot be resolved or parsed
	 */
	public void link(OperationalTransformation transformation) throws QvtoParseException {
		Map<Module, Module> stubToResolved = new HashMap<>();
		Set<String> visited = new HashSet<>();
		visited.add(transformation.getName());
		linkUnit(transformation, visited, stubToResolved);

		// Update TransformationInstantiationExp references from stubs to resolved modules
		if (!stubToResolved.isEmpty()) {
			updateTransformationInstantiationRefs(transformation, stubToResolved);
		}

		// §8.2.1.4: a name the parse could not place may be an intermediate property of a module
		// this unit extends, which was a stub until just now. The question was deferred to here
		// so that correct code is not rejected and a real typo is still caught (#477).
		List<Resource.Diagnostic> stillUnknown =
				policy.parserSupport().unresolvedAfterLink(transformation);
		if (!stillUnknown.isEmpty()) {
			throw new QvtoParseException(stillUnknown.stream()
					.map(Resource.Diagnostic::getMessage).collect(Collectors.joining("; ")),
					null, stillUnknown);
		}
	}

	/**
	 * Links the modules of one unit: the given one and those defined inline beside it, whose
	 * declarations stand in the same source and so are reported together.
	 */
	private void linkUnit(Module module, Set<String> visited,
			Map<Module, Module> stubToResolved) throws QvtoParseException {
		LinkDiagnostics failures = new LinkDiagnostics();
		linkModule(module, visited, stubToResolved, failures);
		if (failures.hasErrors()) {
			throw new QvtoParseException(failures.message(), failures.cause(), failures.getDiagnostics());
		}
	}

	private void linkModule(Module module, Set<String> visited,
			Map<Module, Module> stubToResolved, LinkDiagnostics failures) {
		// Build index of inline-defined (non-stub) modules for local resolution.
		// When the parser encounters "library Foo() { ... }" and "access Foo" in
		// the same compilation unit, it creates both an inline Library AND a stub.
		// The stub must be resolved to the inline Library before trying external resolvers.
		Map<String, Module> inlineModules = new HashMap<>();
		for (ModuleImport imp : module.getModuleImport()) {
			Module imported = imp.getImportedModule();
			if (imported != null && !isLinkerStub(imported) && imported.getName() != null) {
				inlineModules.put(imported.getName(), imported);
			}
		}

		for (ModuleImport imp : module.getModuleImport()) {
			Module imported = imp.getImportedModule();
			if (imported == null) {
				continue;
			}
			// Only stub modules (created by the parser for external imports) carry
			// the linker-stub annotation. Inline-defined modules (forward declarations,
			// libraries with body) do NOT have this annotation and are already resolved.
			if (!isLinkerStub(imported)) {
				// Already resolved (e.g. inline library from same parse unit)
				String name = imported.getName();
				if (name != null && visited.add(name)) {
					linkModule(imported, visited, stubToResolved, failures);
				}
				continue;
			}

			String qualifiedName = imported.getName();
			if (qualifiedName == null) {
				continue;
			}

			// Cycle detection
			if (!visited.add(qualifiedName)) {
				failures.add("Circular import detected: " + qualifiedName, policy.parserSupport().positionOf(imp),
						null);
				continue;
			}

			try {
				linkImport(imp, imported, qualifiedName, inlineModules, visited, stubToResolved, failures);
			} catch (QvtoParseException failure) {
				// Placed at this declaration even when the failure lies deeper, in an imported
				// unit's own imports: this is the line the unit being linked can change.
				failures.add(failure.getMessage(), policy.parserSupport().positionOf(imp), failure);
			}
		}
		resolveOverrides(module, failures);
	}

	/**
	 * §8.2.1.10: an operation "may override an existing imperative operation defined in a higher
	 * level of the inheritance tree. In this case, the name of the overriding operation must be
	 * the same as the overridden operation and the signature must be compliant (same number of
	 * parameters, and the type of each parameter of the overriding operation should comply with
	 * the type of the corresponding parameter in the overridden operation)". The overridden
	 * operation is what {@code ImperativeOperation.overridden} names — "an operation of an
	 * imported transformation or library". Known only now, with the imported module in hand
	 * (#347, #378).
	 */
	private void resolveOverrides(Module module, LinkDiagnostics failures) {
		for (ModuleImport imp : module.getModuleImport()) {
			Module base = imp.getImportedModule();
			if (imp.getKind() != ImportKind.EXTENSION || base == null || isLinkerStub(base)) {
				continue;
			}
			for (ImperativeOperation operation : operationsOf(module)) {
				for (ImperativeOperation inherited : operationsOf(base)) {
					if (overrides(operation, inherited)) {
						operation.setOverridden(inherited);
						checkCompliance(operation, inherited, failures);
					}
				}
			}
		}
	}

	/** Same kind, name, context and number of parameters: the one takes the other's place. */
	private static boolean overrides(ImperativeOperation operation, ImperativeOperation inherited) {
		return operation != inherited && operation.eClass() == inherited.eClass()
				&& operation.getName() != null && operation.getName().equals(inherited.getName())
				&& sameType(contextType(operation), contextType(inherited))
				&& parameters(operation).size() == parameters(inherited).size();
	}

	private void checkCompliance(ImperativeOperation operation, ImperativeOperation inherited,
			LinkDiagnostics failures) {
		List<EParameter> own = parameters(operation);
		List<EParameter> theirs = parameters(inherited);
		for (int i = 0; i < own.size(); i++) {
			if (!OclTypeRules.conformsTo(own.get(i).getEType(), theirs.get(i).getEType())) {
				failures.add("Operation '" + operation.getName() + "' overrides the one of " + inherited.getEContainingClass().getName()
						+ ", but its parameter '" + own.get(i).getName() + "' is a " + OclTypeRules.nameOf(own.get(i).getEType())
						+ ", which does not comply with " + OclTypeRules.nameOf(theirs.get(i).getEType()) + " (§8.2.1.10)",
						policy.parserSupport().positionOf(operation), null);
			}
		}
	}

	private static List<ImperativeOperation> operationsOf(Module module) {
		List<ImperativeOperation> operations = new ArrayList<>();
		for (EClassifier classifier : module.getEClassifiers()) {
			if (classifier instanceof EClass moduleClass) {
				for (EOperation operation : moduleClass.getEOperations()) {
					if (operation instanceof ImperativeOperation imperative) {
						operations.add(imperative);
					}
				}
			}
		}
		return operations;
	}

	private static EClassifier contextType(ImperativeOperation operation) {
		return operation.getContext() != null ? operation.getContext().getEType() : null;
	}

	/** The parameters of an operation, without its results. */
	private static List<EParameter> parameters(ImperativeOperation operation) {
		return operation.getEParameters().stream().filter(p -> !operation.getResult().contains(p)).toList();
	}

	private static boolean sameType(EClassifier a, EClassifier b) {
		return a == b || a != null && b != null && OclTypeRules.normalize(a) == OclTypeRules.normalize(b);
	}

	private void linkImport(ModuleImport imp, Module stub, String qualifiedName,
			Map<String, Module> inlineModules, Set<String> visited, Map<Module, Module> stubToResolved,
			LinkDiagnostics failures) throws QvtoParseException {
		// Try inline-defined modules first (same compilation unit)
		Module resolved = inlineModules.get(qualifiedName);
		if (resolved != null) {
			stubToResolved.put(stub, resolved);
			imp.setImportedModule(resolved);
			if (!resolved.isIsBlackbox()) {
				// the same source: its declarations are reported with this unit's own
				linkModule(resolved, visited, stubToResolved, failures);
			}
			return;
		}

		// Try unit resolvers
		resolved = resolveModule(qualifiedName);

		// Fallback: try blackbox registry
		if (resolved == null) {
			resolved = resolveBlackboxModule(qualifiedName);
		}

		if (resolved == null) {
			throw new QvtoParseException("Cannot resolve import: " + qualifiedName);
		}

		// Track stub→resolved mapping for TransformationInstantiationExp updates
		stubToResolved.put(stub, resolved);
		imp.setImportedModule(resolved);

		// Recursively link the imported module's own imports
		// (blackbox modules have no own imports, but regular modules may)
		if (!resolved.isIsBlackbox()) {
			try {
				linkUnit(resolved, visited, stubToResolved);
			} catch (QvtoParseException failure) {
				throw new QvtoParseException("In import '" + qualifiedName + "': " + failure.getMessage(), failure);
			}
		}
	}

	/**
	 * Walks the AST of the transformation and updates all
	 * {@link TransformationInstantiationExp} references from stubs to resolved modules.
	 */
	void updateTransformationInstantiationRefs(
			OperationalTransformation transformation,
			Map<Module, Module> stubToResolved) {
		Iterator<EObject> it = transformation.eAllContents();
		while (it.hasNext()) {
			EObject obj = it.next();
			if (obj instanceof TransformationInstantiationExp tie) {
				OperationalTransformation oldRef = tie.getImportedTransformation();
				if (oldRef != null) {
					Module resolved = stubToResolved.get(oldRef);
					if (resolved instanceof OperationalTransformation resolvedOt) {
						tie.setImportedTransformation(resolvedOt);
					}
				}
			}
		}
	}

	private Module resolveModule(String qualifiedName) throws QvtoParseException {
		// D29: Allow-list enforcement for unit modules
		if (!policy.allowedUnitModules().isEmpty() && !policy.allowedUnitModules().contains(qualifiedName)) {
			return null;
		}
		Optional<QvtoUnit> unit;
		try {
			unit = ResolutionPolicy.resolve(qualifiedName, sources(policy.unitResolvers()));
		} catch (UnitResolutionException failure) {
			throw new QvtoParseException("Cannot resolve import '" + qualifiedName + "': " + failure.getMessage(),
					failure);
		}
		return unit.isPresent() ? toModule(referencedUnits().dereference(unit.get())) : null;
	}

	/** The configured resolvers as sources, in configuration order — the order that decides. */
	static List<ResolutionPolicy.Source<QvtoUnit>> sources(List<QvtoUnitResolver> resolvers) {
		List<ResolutionPolicy.Source<QvtoUnit>> sources = new ArrayList<>();
		for (QvtoUnitResolver resolver : resolvers) {
			sources.add(ResolutionPolicy.Source.of(resolver.getClass().getName(), resolver::resolveUnit));
		}
		return sources;
	}

	/**
	 * Resolves a blackbox library by qualified name and creates a synthetic
	 * {@link Library} module with blackbox operations as EOperations.
	 */
	Module resolveBlackboxModule(String qualifiedName) {
		if (policy.blackboxRegistry() == null) {
			return null;
		}
		// D29: Allow-list enforcement for blackbox modules
		if (!policy.allowedBlackboxModules().isEmpty() && !policy.allowedBlackboxModules().contains(qualifiedName)) {
			return null;
		}
		// D29: and a ceiling on how many distinct libraries one link may pull in, counted
		// over the whole link rather than per import, so a chain of imports cannot walk
		// past it one module at a time.
		if (!resolvedBlackboxModules.contains(qualifiedName)
				&& resolvedBlackboxModules.size() >= policy.maxBlackboxLibraries()) {
			return null;
		}
		Optional<QvtoBlackboxLibrary> optLib = policy.blackboxRegistry().getLibrary(qualifiedName);
		if (optLib.isEmpty()) {
			return null;
		}
		QvtoBlackboxLibrary bbLib = optLib.get();
		resolvedBlackboxModules.add(qualifiedName);

		// Create synthetic Library module
		Library library = QVTO.createLibrary();
		library.setName(bbLib.getModuleName());
		library.setIsBlackbox(true);

		// Create module class (like parser does for regular modules)
		EClass moduleClass = EcoreFactory.eINSTANCE.createEClass();
		moduleClass.setName(bbLib.getModuleName());
		library.getEClassifiers().add(moduleClass);

		// Create synthetic Helper for each operation descriptor
		for (BlackboxOperationDescriptor desc : bbLib.getOperationDescriptors()) {
			Helper helper = QVTO.createHelper();
			helper.setName(desc.getName());
			helper.setIsBlackbox(true);
			helper.setIsQuery(true);

			// Set return type
			helper.setEType(desc.getReturnType());

			// Set context parameter if contextual
			EClassifier ctxType = desc.getContextType();
			if (ctxType != null) {
				VarParameter ctxParam = QVTO.createVarParameter();
				ctxParam.setName("self");
				ctxParam.setEType(ctxType);
				helper.setContext(ctxParam);
			}

			// Set parameters
			for (EClassifier paramType : desc.getParameterTypes()) {
				VarParameter param = QVTO.createVarParameter();
				param.setName("arg" + helper.getEParameters().size());
				param.setEType(paramType);
				helper.getEParameters().add(param);
			}

			moduleClass.getEOperations().add(helper);
		}

		return library;
	}

	private Module toModule(QvtoUnit unit) throws QvtoParseException {
		Module module = switch (unit) {
			case QvtoUnit.CompiledUnit compiled -> compiled.transformation();
			case QvtoUnit.SourceUnit source -> policy.parserSupport().parse(
					source.source(), source.qualifiedName(), policy.packageRegistry());
			// dereferenced before any switch sees it
			case QvtoUnit.ResourceUnit reference -> toModule(referencedUnits().dereference(reference));
		};
		return unwrapLibrary(module);
	}

	private QvtoReferencedUnits referencedUnits() {
		if (referencedUnits == null) {
			referencedUnits = new QvtoReferencedUnits(policy.packageRegistry());
		}
		return referencedUnits;
	}

	/**
	 * The module an import actually means. For a standalone library source the parser wraps the
	 * library in a synthetic transformation; if that transformation has no module class of its own
	 * but an inline library that has, the library is what the importer wants.
	 */
	static Module unwrapLibrary(Module module) {
		if (module instanceof OperationalTransformation ot
				&& QvtoOperationResolver.findModuleClassIn(ot) == null) {
			for (ModuleImport mi : ot.getModuleImport()) {
				Module imported = mi.getImportedModule();
				if (imported instanceof Library lib
						&& QvtoOperationResolver.findModuleClassIn(lib) != null) {
					return lib;
				}
			}
		}
		return module;
	}

	static boolean isLinkerStub(Module module) {
		return module.getEAnnotation(QvtoParserSupport.LINKER_STUB_ANNOTATION) != null;
	}
}
