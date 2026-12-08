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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.fennec.m2x.model.qvtoperational.Constructor;
import org.eclipse.fennec.m2x.model.qvtoperational.DirectionKind;
import org.eclipse.fennec.m2x.model.qvtoperational.ImperativeOperation;
import org.eclipse.fennec.m2x.model.qvtoperational.Module;
import org.eclipse.fennec.m2x.model.qvtoperational.ModuleImport;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.model.qvtoperational.VarParameter;

/**
 * Resolves operations, mappings, and constructors within a transformation
 * and its imported modules (§8.1.14, §8.2.1.4, §8.2.1.13).
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
class QvtoOperationResolver {

	/** The OCL primitives a declared type is matched against by name (§8.3.1). */
	private static final Set<String> PRIMITIVES = Set.of("String", "Integer", "Real", "Boolean");

	private static final Map<Class<?>, Class<?>> BOXED = Map.of(
			boolean.class, Boolean.class, byte.class, Byte.class, char.class, Character.class,
			short.class, Short.class, int.class, Integer.class, long.class, Long.class,
			float.class, Float.class, double.class, Double.class);

	private final OperationalTransformation transformation;
	private EClass cachedModuleClass;
	private boolean moduleClassResolved;
	private Map<String, List<ImperativeOperation>> operationIndex;

	QvtoOperationResolver(OperationalTransformation transformation) {
		this.transformation = Objects.requireNonNull(transformation);
	}

	/**
	 * Finds the main() entry operation in the transformation's module class.
	 */
	ImperativeOperation findMainOperation() {
		EClass moduleClass = findModuleClass();
		if (moduleClass == null) {
			return null;
		}
		for (EOperation op : moduleClass.getEOperations()) {
			if (op instanceof ImperativeOperation impOp && "main".equals(op.getName())) {
				return impOp;
			}
		}
		return null;
	}

	/**
	 * Finds the module EClass (named like the transformation) within the transformation.
	 */
	EClass findModuleClass() {
		if (!moduleClassResolved) {
			String name = transformation.getName();
			cachedModuleClass = transformation.getEClassifiers().stream()
					.filter(EClass.class::isInstance)
					.map(EClass.class::cast)
					.filter(c -> c.getName().equals(name))
					.findFirst()
					.orElse(null);
			moduleClassResolved = true;
		}
		return cachedModuleClass;
	}

	/**
	 * Finds the internal module EClass within any Module (transformation or library).
	 */
	static EClass findModuleClassIn(Module module) {
		String name = module.getName();
		if (name == null) {
			return null;
		}
		return module.getEClassifiers().stream()
				.filter(EClass.class::isInstance)
				.map(EClass.class::cast)
				.filter(c -> c.getName().equals(name))
				.findFirst()
				.orElse(null);
	}

	/**
	 * Finds all imperative operations with the given name across the transformation
	 * and imported modules. Used for implicit disjunction (§8.1.14.2).
	 * Respects selective import visibility via {@code ModuleImport.importedNames}.
	 */
	List<ImperativeOperation> findAllOperations(String name) {
		if (operationIndex == null) {
			operationIndex = buildOperationIndex();
		}
		return operationIndex.getOrDefault(name, List.of());
	}

	private Map<String, List<ImperativeOperation>> buildOperationIndex() {
		Map<String, List<ImperativeOperation>> index = new HashMap<>();
		// 1. Index main transformation module class
		EClass moduleClass = findModuleClass();
		if (moduleClass != null) {
			addOperations(moduleClass, null, index);
		}
		// 2. Index imported modules (§8.1.4: library operations accessible via import), and the
		// modules those import in turn: §8.2.1.4 makes an imported module's operations the
		// importing module's own, so they travel with it. Breadth first and every module once —
		// a diamond or a cycle in the import graph is walked a single time (#492).
		Set<Module> seen = new HashSet<>();
		seen.add(transformation);
		Deque<Module> queue = new ArrayDeque<>();
		indexImports(transformation, true, index, seen, queue);
		while (!queue.isEmpty()) {
			indexImports(queue.remove(), false, index, seen, queue);
		}
		return index;
	}

	/**
	 * Indexes the modules one module imports and queues them for their own imports.
	 *
	 * <p>§8.4 selective visibility — {@code from X import a, b;} — is applied to what the unit
	 * being executed imports itself, which is what the declaration speaks about. It is not
	 * carried further down: the index is one flat table for the whole execution, so narrowing a
	 * deeper module would take its operations away from the module that imports it in full.
	 */
	private void indexImports(Module module, boolean selective,
			Map<String, List<ImperativeOperation>> index, Set<Module> seen, Deque<Module> queue) {
		for (ModuleImport mi : module.getModuleImport()) {
			Module imported = mi.getImportedModule();
			if (imported == null || !seen.add(imported)) {
				continue;
			}
			List<String> importedNames = mi.getImportedNames();
			Set<String> visible = selective && !importedNames.isEmpty() ? Set.copyOf(importedNames) : null;
			EClass importedModuleClass = findModuleClassIn(imported);
			if (importedModuleClass != null) {
				addOperations(importedModuleClass, visible, index);
			}
			queue.add(imported);
		}
	}

	/** Adds the module class's imperative operations, those {@code visible} names if given. */
	private static void addOperations(EClass moduleClass, Set<String> visible,
			Map<String, List<ImperativeOperation>> index) {
		for (EOperation op : moduleClass.getEOperations()) {
			if (op instanceof ImperativeOperation impOp
					&& (visible == null || visible.contains(op.getName()))) {
				index.computeIfAbsent(op.getName(), k -> new ArrayList<>()).add(impOp);
			}
		}
	}

	/**
	 * Finds an imperative operation by name in the transformation's module class
	 * and imported modules (§8.2.1.4 ModuleImport).
	 */
	ImperativeOperation findOperation(String name, Object contextType) {
		List<ImperativeOperation> all = findAllOperations(name);
		return all.isEmpty() ? null : all.get(0);
	}

	/**
	 * Filters candidates by context type compatibility, then sorts by specificity
	 * (§8.1.14.2/§8.1.14.3). Most-derived context type first.
	 */
	static List<ImperativeOperation> filterAndSortByType(
			List<ImperativeOperation> candidates, Object sourceObj) {
		if (!(sourceObj instanceof EObject eObj)) {
			return candidates;
		}
		EClass sourceClass = eObj.eClass();
		// Filter: only candidates whose context type is compatible with sourceObj
		List<ImperativeOperation> compatible = new ArrayList<>();
		for (ImperativeOperation op : candidates) {
			EClassifier ct = contextType(op);
			// Element (§8.3.4, EObject) is the context of every model object, whose class does not
			// list it among its supertypes (#345)
			if (ct == null || ct == EcorePackage.Literals.EOBJECT
					|| (ct instanceof EClass ctClass && ctClass.isSuperTypeOf(sourceClass))) {
				compatible.add(op);
			}
		}
		if (compatible.isEmpty()) {
			// §8.2.1.15: no candidate conforms — the call answers null, it does not try them all (#333)
			return compatible;
		}
		// Sort: most-derived context type first
		compatible.sort((a, b) -> {
			EClassifier typeA = contextType(a);
			EClassifier typeB = contextType(b);
			if (typeA == typeB) return 0;
			if (typeA == null) return 1;
			if (typeB == null) return -1;
			if (typeA instanceof EClass ca && typeB instanceof EClass cb) {
				if (ca.isSuperTypeOf(cb)) return 1;
				if (cb.isSuperTypeOf(ca)) return -1;
			}
			return 0;
		});
		return compatible;
	}

	/**
	 * Returns the context type of an imperative operation, or null if non-contextual.
	 */
	static EClassifier contextType(ImperativeOperation op) {
		VarParameter ctx = op.getContext();
		return ctx != null ? ctx.getEType() : null;
	}

	/**
	 * The overload a call reaches (§8.2.1.10, §8.1.14.3): among operations of one name that take
	 * the call, the one whose parameters all take their argument, the most specific where several
	 * do. Where none fits, the one that fits best, so the call still reaches a body and what is
	 * reported names the nearest miss (#506).
	 *
	 * @param candidates the operations of that name the call could mean, in declaration order
	 * @param args the argument values
	 * @return the chosen operation, or {@code null} where there is no candidate
	 */
	static ImperativeOperation chooseOverload(List<ImperativeOperation> candidates, Object[] args) {
		if (candidates.size() < 2) {
			return candidates.isEmpty() ? null : candidates.get(0);
		}
		ImperativeOperation best = null;
		for (ImperativeOperation candidate : candidates) {
			if (mismatches(candidate, args) == 0 && (best == null || moreSpecific(candidate, best))) {
				best = candidate;
			}
		}
		if (best != null) {
			return best;
		}
		for (ImperativeOperation candidate : candidates) {
			if (best == null || mismatches(candidate, args) < mismatches(best, args)) {
				best = candidate;
			}
		}
		return best;
	}

	/** The parameters an operation is called with: its own, less the result parameters. */
	static List<VarParameter> formalParametersOf(ImperativeOperation operation) {
		List<VarParameter> formals = new ArrayList<>();
		for (Object param : operation.getEParameters()) {
			if (param instanceof VarParameter vp && !operation.getResult().contains(vp)) {
				formals.add(vp);
			}
		}
		return formals;
	}

	/**
	 * How many arguments the operation's parameters do not take. An out or inout parameter
	 * carries a value back rather than in, so what stands there now says nothing about the call.
	 */
	private static int mismatches(ImperativeOperation candidate, Object[] args) {
		int mismatches = 0;
		List<VarParameter> formals = formalParametersOf(candidate);
		for (int i = 0; i < formals.size() && i < args.length; i++) {
			VarParameter formal = formals.get(i);
			if (formal.getKind() != DirectionKind.OUT && formal.getKind() != DirectionKind.INOUT
					&& !conforms(formal.getEType(), args[i])) {
				mismatches++;
			}
		}
		return mismatches;
	}

	/** Whether every parameter of one operation conforms to the other's, and one is narrower. */
	private static boolean moreSpecific(ImperativeOperation candidate, ImperativeOperation other) {
		List<VarParameter> mine = formalParametersOf(candidate);
		List<VarParameter> theirs = formalParametersOf(other);
		if (mine.size() != theirs.size()) {
			return false;
		}
		boolean narrower = false;
		for (int i = 0; i < mine.size(); i++) {
			EClassifier parameter = mine.get(i).getEType();
			EClassifier otherParameter = theirs.get(i).getEType();
			if (parameter == otherParameter) {
				continue;
			}
			if (!conformsTo(parameter, otherParameter)) {
				return false;
			}
			narrower = narrower || !conformsTo(otherParameter, parameter);
		}
		return narrower;
	}

	/** Whether one declared type conforms to another (§8.3.1: Integer conforms to Real). */
	private static boolean conformsTo(EClassifier narrow, EClassifier wide) {
		if (narrow == wide || wide == null || wide == EcorePackage.Literals.EOBJECT) {
			return true;
		}
		if (narrow == null) {
			return false;
		}
		if (wide instanceof EClass wideClass) {
			return narrow instanceof EClass narrowClass && wideClass.isSuperTypeOf(narrowClass);
		}
		String widePrimitive = primitiveName(wide);
		String narrowPrimitive = primitiveName(narrow);
		if (widePrimitive != null && narrowPrimitive != null) {
			return widePrimitive.equals(narrowPrimitive)
					|| "Real".equals(widePrimitive) && "Integer".equals(narrowPrimitive);
		}
		Class<?> wideInstance = wide.getInstanceClass();
		Class<?> narrowInstance = narrow.getInstanceClass();
		return wideInstance != null && narrowInstance != null
				&& boxed(wideInstance).isAssignableFrom(boxed(narrowInstance));
	}

	/**
	 * Whether a value can stand for a declared type. Null conforms to every type
	 * (OCL §7.4.7), and a whole number stands for a Real (§8.3.1).
	 */
	static boolean conforms(EClassifier declared, Object value) {
		if (declared == null || value == null) {
			return true;
		}
		if (declared instanceof EClass declaredClass) {
			return declaredClass == EcorePackage.Literals.EOBJECT || declaredClass.isInstance(value);
		}
		String primitive = primitiveName(declared);
		if (primitive != null) {
			return switch (primitive) {
				case "String" -> value instanceof String;
				case "Boolean" -> value instanceof Boolean;
				case "Integer" -> isWholeNumber(value);
				default -> value instanceof Number;
			};
		}
		Class<?> expected = declared.getInstanceClass();
		return expected == null || boxed(expected).isInstance(value);
	}

	/**
	 * The OCL primitive a declared type stands for (§8.3.1), or {@code null} where it is none of
	 * them. The parser gives a parameter of a helper an {@code EDataType} named like the
	 * primitive and carrying no instance class, so the name is what there is to go by.
	 */
	private static String primitiveName(EClassifier type) {
		Class<?> instance = type.getInstanceClass();
		if (instance == null) {
			String name = type.getName();
			return PRIMITIVES.contains(name) ? name : null;
		}
		instance = boxed(instance);
		if (instance == String.class) {
			return "String";
		}
		if (instance == Boolean.class) {
			return "Boolean";
		}
		if (instance == Double.class || instance == Float.class || instance == BigDecimal.class) {
			return "Real";
		}
		return isWholeNumberClass(instance) ? "Integer" : null;
	}

	private static boolean isWholeNumber(Object value) {
		return value != null && isWholeNumberClass(value.getClass());
	}

	private static boolean isWholeNumberClass(Class<?> type) {
		return type == Integer.class || type == Long.class || type == Short.class
				|| type == Byte.class || type == BigInteger.class;
	}

	private static Class<?> boxed(Class<?> type) {
		return BOXED.getOrDefault(type, type);
	}

	/**
	 * Finds a constructor for the given EClass by matching the class name and argument count.
	 * §8.2.1.13: Constructor name is usually the class name. Constructors are looked up
	 * in the module's operations list.
	 */
	Constructor findConstructor(EClass eClass, int argCount) {
		EClass moduleClass = findModuleClass();
		if (moduleClass == null) {
			return null;
		}
		String className = eClass.getName();
		for (EOperation op : moduleClass.getEOperations()) {
			if (op instanceof Constructor ctor && className.equals(op.getName())) {
				// Match by argument count (excluding result params)
				int paramCount = ctor.getEParameters().size();
				if (ctor.getResult() != null) {
					paramCount -= ctor.getResult().size();
				}
				if (paramCount == argCount) {
					return ctor;
				}
			}
		}
		return null;
	}
}
