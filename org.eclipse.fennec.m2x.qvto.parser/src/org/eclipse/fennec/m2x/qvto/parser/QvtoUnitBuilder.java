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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.eclipse.emf.ecore.EAnnotation;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EDataType;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EOperation;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EParameter;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.ETypedElement;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fennec.m2x.model.imperativeocl.ImperativeOclFactory;
import org.eclipse.fennec.m2x.model.imperativeocl.Typedef;
import org.eclipse.fennec.m2x.model.ocl.CollectionKind;
import org.eclipse.fennec.m2x.model.ocl.CollectionType;
import org.eclipse.fennec.m2x.model.ocl.OclExpression;
import org.eclipse.fennec.m2x.model.ocl.OclFactory;
import org.eclipse.fennec.m2x.model.ocl.OclType;
import org.eclipse.fennec.m2x.model.ocl.PrimitiveType;
import org.eclipse.fennec.m2x.model.ocl.StringLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.Variable;
import org.eclipse.fennec.m2x.model.qvtbase.QvtbaseFactory;
import org.eclipse.fennec.m2x.model.qvtbase.Transformation;
import org.eclipse.fennec.m2x.model.qvtoperational.Constructor;
import org.eclipse.fennec.m2x.model.qvtoperational.ContextualProperty;
import org.eclipse.fennec.m2x.model.qvtoperational.DirectionKind;
import org.eclipse.fennec.m2x.model.qvtoperational.EntryOperation;
import org.eclipse.fennec.m2x.model.qvtoperational.Helper;
import org.eclipse.fennec.m2x.model.qvtoperational.ImperativeOperation;
import org.eclipse.fennec.m2x.model.qvtoperational.ImportKind;
import org.eclipse.fennec.m2x.model.qvtoperational.Library;
import org.eclipse.fennec.m2x.model.qvtoperational.MappingBody;
import org.eclipse.fennec.m2x.model.qvtoperational.MappingOperation;
import org.eclipse.fennec.m2x.model.qvtoperational.MappingParameter;
import org.eclipse.fennec.m2x.model.qvtoperational.ModelParameter;
import org.eclipse.fennec.m2x.model.qvtoperational.ModelType;
import org.eclipse.fennec.m2x.model.qvtoperational.Module;
import org.eclipse.fennec.m2x.model.qvtoperational.ModuleImport;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationBody;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.model.qvtoperational.QvtOperationalFactory;
import org.eclipse.fennec.m2x.model.qvtoperational.VarParameter;
import org.eclipse.fennec.m2x.ocl.api.ParseDiagnostic;
import org.eclipse.fennec.m2x.ocl.api.SourcePosition;
import org.eclipse.fennec.m2x.ocl.parser.AbstractExpressionBuilder;

/**
 * Visitor that transforms module-level ANTLR4 parse tree nodes into QVT-O EMF AST nodes.
 *
 * <p>Handles transformation/library definitions, mapping operations, helpers, queries,
 * constructors, entry points, model types, imports, properties, intermediate classes,
 * tags, and typedefs.
 *
 * <p>Delegates expression-level subtrees to a {@link QvtoExpressionBuilder} instance.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
class QvtoUnitBuilder extends QvtOBaseVisitor<Object> {

	private static final OclFactory OCL = OclFactory.eINSTANCE;
	private static final ImperativeOclFactory IMP = ImperativeOclFactory.eINSTANCE;
	private static final QvtOperationalFactory QVTO = QvtOperationalFactory.eINSTANCE;
	/** nsURI prefix of a unit's intermediate package; the module name completes it. */
	private static final String INTERMEDIATE_NS_PREFIX =
			"http://www.eclipse.org/fennec/m2x/qvto/intermediate/";

	/**
	 * EAnnotation source used to mark stub modules that need link-time resolution.
	 * Inline-defined modules (parsed in the same compilation unit) do NOT carry this
	 * annotation, allowing the linker to distinguish stubs from forward declarations.
	 */
	static final String LINKER_STUB_ANNOTATION = "qvto.linker.stub";

	/**
	 * EAnnotation source marking the stand-in for a type name the parse could not place. The
	 * class a module this unit extends declares answers for it once the bases stand, and the
	 * mark is what tells a later phase — the link, or the binder of a prepared unit — which
	 * classes are waiting for one (§8.2.1.4, #484).
	 */
	static final String DEFERRED_TYPE_ANNOTATION = "qvto.deferred.type";

	/**
	 * EAnnotation source for mapping-level 'refines' clause (§8.4.7, D40).
	 * Used on MappingOperation (key: "refinedRelation") for engine-level resolution.
	 * Rule is abstract in qvtbase, so we cannot create a stub — the engine resolves
	 * the name to a Relation instance from the QVT-R transformation at execution time.
	 */
	static final String REFINES_ANNOTATION = "http://www.eclipse.org/fennec/m2x/qvto/refines";

	/**
	 * EAnnotation source carrying the intermediate declarations of a module that is not an
	 * {@code OperationalTransformation}. §8.4 lets any module body declare them; §8.2.1.1 gives
	 * only {@code OperationalTransformation} somewhere to put them. A {@code Library} parks them
	 * here, in {@code contents} for properties and {@code references} for classes, so that a
	 * transformation extending it sees them (§8.2.1.4, #477).
	 */
	static final String MODULE_INTERMEDIATE_ANNOTATION =
			"http://www.eclipse.org/fennec/m2x/qvto/intermediate-declarations";

	private record PendingExtension(MappingOperation mapping, String kind, String name) {}

	/** An {@code @extent} of a mapping parameter, resolved once the model parameters are known. */
	private record PendingExtentLocation(MappingParameter parameter, Token extent) {}

	private final EPackage.Registry packageRegistry;
	private final List<Resource.Diagnostic> diagnostics = new ArrayList<>();
	/** Module-local type names from {@code typedef}, shared with the expression builder. */
	private final Map<String, EClassifier> localTypes = new HashMap<>();
	/** The packages declared with modeltype; the scope of unqualified type names (#158). */
	private final Set<EPackage> declaredPackages = new LinkedHashSet<>();
	/** The metamodel of each modeltype, by the name it declared: the qualifier of its types (#442). */
	private final Map<String, List<EPackage>> modelTypes = new LinkedHashMap<>();
	/** Whether the unit-level module elements have been through the pre-passes (#499). */
	private boolean unitElementsPrePassed;
	private QvtoEnvironment environment;
	private QvtoExpressionBuilder expressionBuilder;
	private final List<PendingExtension> pendingExtensions = new ArrayList<>();
	private final List<PendingExtentLocation> pendingExtentLocations = new ArrayList<>();
	private final Map<String, Module> importedModuleStubs = new HashMap<>();

	/**
	 * Where each import declaration stood — the link phase resolves them after parsing and
	 * places what it cannot resolve here (#264).
	 */
	private final Map<EObject, SourcePosition> importPositions = new IdentityHashMap<>();
	/** The positions the builders of earlier operations recorded (#116). */
	private final Map<EObject, SourcePosition> earlierPositions = new IdentityHashMap<>();
	/** The signatures of the unit's helpers and queries, known before any body is built (#378). */
	private final List<AbstractExpressionBuilder.Definition> definitions = new ArrayList<>();
	/** The declared result type of each mapping, by name, known before any body is built. */
	private final Map<String, List<EClassifier>> mappingResults = new HashMap<>();
	/** Warnings of this parse, reported when the transformation runs (#430). */
	private final List<Resource.Diagnostic> warnings = new ArrayList<>();
	/** Properties that resolved nowhere, checked once the unit is complete (#430). */
	private final List<QvtoExpressionBuilder.UnknownProperty> unknownProperties = new ArrayList<>();
	/** Type names that resolved nowhere, checked once the unit is complete (#484). */
	private final List<QvtoExpressionBuilder.UnresolvedType> unresolvedTypes = new ArrayList<>();
	/** The model types the unit declares, by name: §8.2.1.6 makes each of them a type. */
	private final Map<String, ModelType> declaredModelTypes = new LinkedHashMap<>();
	/** What this unit knows so far, shared with every expression builder it creates. */
	private final QvtoScope scope;
	private String intermediatePackageUri;
	private EPackage intermediatePackage;

	QvtoUnitBuilder(EPackage.Registry packageRegistry) {
		this.packageRegistry = packageRegistry;
		this.environment = QvtoEnvironment.root();
		this.scope = new QvtoScope(importedModuleStubs, localTypes, diagnostics, warnings, unknownProperties,
				unresolvedTypes, declaredPackages, modelTypes, declaredModelTypes, definitions,
				mappingResults);
		this.expressionBuilder = new QvtoExpressionBuilder(environment, packageRegistry, scope);
	}

	// ==================== Entry Point ====================


	/**
	 * Keeps the diagnostic position with the descent, for itself and for the expression builder
	 * it delegates to: a declaration's type is resolved from here, so the expression builder
	 * would otherwise report it without a position (#110).
	 */
	@Override
	public Object visit(ParseTree tree) {
		if (tree instanceof ParserRuleContext context && context.getStart() != null) {
			int line = context.getStart().getLine();
			int column = context.getStart().getCharPositionInLine();
			if (expressionBuilder != null) {
				expressionBuilder.positionAt(line, column);
			}
		}
		return super.visit(tree);
	}
	@Override
	public OperationalTransformation visitCompilationUnitEntry(
			QvtOParser.CompilationUnitEntryContext ctx) {
		return visitCompilationUnit(ctx.compilationUnit());
	}

	@Override
	public OperationalTransformation visitCompilationUnit(QvtOParser.CompilationUnitContext ctx) {
		// First pass: find transformation/library and collect modeltypes + inline libraries
		OperationalTransformation transformation = null;
		List<ModelType> modelTypes = new ArrayList<>();
		List<Library> inlineLibraries = new ArrayList<>();

		// §8.4.7 puts a modeltype and a transformation in one list of unit elements, with no
		// ordering between them, and §8.4.8.1 resolves a type name against the model types
		// "declared in the module". The metamodels of the unit are therefore registered before
		// anything that names their types is built (#502).
		for (QvtOParser.UnitElementContext elemCtx : ctx.unitElement()) {
			if (elemCtx.modeltypeDecl() != null) {
				modelTypes.add(visitModeltypeDecl(elemCtx.modeltypeDecl()));
			}
		}

		for (QvtOParser.UnitElementContext elemCtx : ctx.unitElement()) {
			if (elemCtx.transformationDef() != null) {
				transformation = visitTransformationDef(elemCtx.transformationDef());
			} else if (elemCtx.libraryDef() != null) {
				Library lib = visitLibraryDef(elemCtx.libraryDef());
				inlineLibraries.add(lib);
			}
		}

		// §8.4.1: the unit of this file, which the unit-level imports belong to. For a standalone
		// library that is the library, not the wrapper below: the wrapper is dropped again when
		// the library is imported somewhere, and took the imports with it (#493).
		Library unitLibrary = null;
		if (transformation == null) {
			// Standalone library — wrap as transformation for uniform return type
			if (!inlineLibraries.isEmpty()) {
				Library firstLib = inlineLibraries.get(0);
				unitLibrary = firstLib;
				transformation = QVTO.createOperationalTransformation();
				transformation.setName(firstLib.getName());
				// Keep firstLib in inlineLibraries so it gets added as implicit import below
			} else {
				transformation = QVTO.createOperationalTransformation();
				transformation.setName("_unnamed");
			}
		}

		// Add all collected modeltypes to transformation
		transformation.getUsedModelType().addAll(modelTypes);

		// Link model parameters to their ModelType declarations
		for (ModelParameter mp : transformation.getModelParameter()) {
			EAnnotation ann = mp.getEAnnotation("qvto.modeltype");
			if (ann != null) {
				String typeName = ann.getDetails().get("name");
				for (ModelType mt : modelTypes) {
					if (mt.getName().equals(typeName)) {
						mp.setEType(mt);
						break;
					}
				}
				if (mp.getEType() == null) {
					// §8.2.1.5: "The type of a ModelParameter is a ModelType or Collection of a
					// ModelType" — before, any other name left the parameter silently untyped
					diagnostics.add(new ParseDiagnostic("Model parameter '" + mp.getName() + "' has the type '"
							+ typeName + "', which is no model type of the transformation (§8.2.1.5)",
							ParseDiagnostic.UNKNOWN_POSITION, ParseDiagnostic.UNKNOWN_POSITION));
				}
				mp.getEAnnotations().remove(ann);
			}
		}

		// Register inline libraries as implicit access imports (§8.1.4)
		for (Library lib : inlineLibraries) {
			ModuleImport imp = QVTO.createModuleImport();
			imp.setKind(ImportKind.ACCESS);
			imp.setImportedModule(lib);
			transformation.getModuleImport().add(imp);
		}

		// §8.4: For declaration form (transformation T(...);) module elements follow at unit level.
		// Set up model parameter environment so top-level elements can reference model params.
		boolean hasTopLevelModuleElements = false;
		for (QvtOParser.UnitElementContext elemCtx : ctx.unitElement()) {
			if (elemCtx.moduleElement() != null) {
				hasTopLevelModuleElements = true;
				break;
			}
		}

		QvtoEnvironment savedEnv = null;
		if (hasTopLevelModuleElements && transformation != null) {
			savedEnv = this.environment;
			for (ModelParameter mp : transformation.getModelParameter()) {
				Variable var = OCL.createVariable();
				var.setName(mp.getName());
				this.environment = this.environment.nested(var);
			}
			updateExpressionBuilder();
		}

		// §8.2.1.3: Pre-pass for top-level IC shells (forward-references). A transformation of
		// this unit has already taken these elements with its own (#499); what is left is a unit
		// without one, where they belong to the library or to the unnamed transformation.
		if (hasTopLevelModuleElements && !unitElementsPrePassed) {
			List<QvtOParser.ModuleElementContext> topLevelElements = new ArrayList<>();
			for (QvtOParser.UnitElementContext elemCtx : ctx.unitElement()) {
				if (elemCtx.moduleElement() != null) {
					topLevelElements.add(elemCtx.moduleElement());
				}
			}
			reportDuplicateTypeDeclarations(topLevelElements);
			preCreateIntermediateClassShells(topLevelElements, transformation);
			// §8.4.7: a typedef is a unit_element as much as a transformation is, so where it
			// stands is not what decides — the same pre-pass the braced form has run since #185
			// was missing here, and only a typedef had to precede its use (#499)
			preRegisterTypedefs(topLevelElements);
			collectOperationSignatures(topLevelElements);
		}

		// Second pass: imports and top-level module elements
		Module unitModule = unitLibrary != null ? unitLibrary : transformation;
		for (QvtOParser.UnitElementContext elemCtx : ctx.unitElement()) {
			if (elemCtx.qvtoImportDecl() != null) {
				ModuleImport imp = visitQvtoImportDecl(elemCtx.qvtoImportDecl());
				unitModule.getModuleImport().add(imp);
			} else if (elemCtx.accessDecl() != null) {
				processAccessDecl(elemCtx.accessDecl(), unitModule);
			} else if (elemCtx.moduleElement() != null) {
				processModuleElement(elemCtx.moduleElement(), transformation);
			}
		}

		// Resolve deferred mapping extensions for top-level module elements
		if (hasTopLevelModuleElements && transformation != null) {
			resolvePendingExtensions(transformation);
			resolvePendingExtentLocations(transformation);
			// §8.4: Resolve opposite properties
			resolveOppositeProperties(transformation);
		}

		if (savedEnv != null) {
			this.environment = savedEnv;
			updateExpressionBuilder();
		}

		return transformation;
	}

	// ==================== Transformation + Library ====================

	@Override
	public OperationalTransformation visitTransformationDef(
			QvtOParser.TransformationDefContext ctx) {
		OperationalTransformation transformation = QVTO.createOperationalTransformation();

		// Qualifiers
		for (QvtOParser.QualifierContext qCtx : ctx.qualifier()) {
			applyQualifier(transformation, qCtx.getText());
		}

		// Name
		transformation.setName(qualifiedNameText(ctx.qualifiedName()));

		// Model parameters
		if (ctx.modelParamList() != null) {
			for (QvtOParser.ModelParamContext paramCtx : ctx.modelParamList().modelParam()) {
				ModelParameter modelParam = buildModelParameter(paramCtx);
				transformation.getModelParameter().add(modelParam);
			}
		}

		// Module usages (access/extends) or transformation refine
		for (QvtOParser.ModuleUsageContext usageCtx : ctx.moduleUsage()) {
			processModuleUsage(transformation, usageCtx);
		}
		if (!ctx.transformationRefine().isEmpty()) {
			// §8.4.7: <transformation_refine> ::= 'refines' <moduleref>
			// Create a stub Transformation with the name set (D40).
			// The engine replaces this stub with the real QVT-R Transformation
			// loaded via QvtdEngine. It may stand beside access/extends (§8.2.1.1, #346).
			QvtOParser.ModuleRefContext refCtx = ctx.transformationRefine(0).moduleRef();
			String refinedName = moduleRefNameText(refCtx.moduleRefName());
			Transformation stub = QvtbaseFactory.eINSTANCE.createTransformation();
			stub.setName(refinedName);
			transformation.setRefined(stub);
		}

		// Set up environment with model parameters as variables
		QvtoEnvironment savedEnv = this.environment;
		for (ModelParameter mp : transformation.getModelParameter()) {
			Variable var = OCL.createVariable();
			var.setName(mp.getName());
			this.environment = this.environment.nested(var);
		}
		updateExpressionBuilder();

		// §8.2.1.3: Pre-pass — create IC shells so forward-references resolve. §8.4.7 puts a
		// transformation and a module element side by side at unit level, and an element beside the
		// braces is this transformation's own, so the pre-passes take those too: the bodies below
		// are built before visitCompilationUnit reaches them, and a declaration standing there was
		// invisible inside the braces, in either order (#499)
		List<QvtOParser.ModuleElementContext> declarations = new ArrayList<>(ctx.moduleElement());
		declarations.addAll(unitLevelElementsBeside(ctx));
		reportDuplicateTypeDeclarations(declarations);
		preCreateIntermediateClassShells(declarations, transformation);
		preRegisterTypedefs(declarations);
		collectOperationSignatures(declarations);

		// Module elements
		for (QvtOParser.ModuleElementContext elemCtx : ctx.moduleElement()) {
			processModuleElement(elemCtx, transformation);
		}

		// Resolve deferred mapping extensions (disjuncts, inherits, merges)
		resolvePendingExtensions(transformation);
		resolvePendingExtentLocations(transformation);

		// §8.4: Resolve opposite properties across all intermediate classes
		resolveOppositeProperties(transformation);

		this.environment = savedEnv;
		updateExpressionBuilder();
		return transformation;
	}

	@Override
	public Library visitLibraryDef(QvtOParser.LibraryDefContext ctx) {
		Library library = QVTO.createLibrary();
		library.setName(qualifiedNameText(ctx.qualifiedName()));

		// Module usages
		for (QvtOParser.ModuleUsageContext usageCtx : ctx.moduleUsage()) {
			processModuleUsage(library, usageCtx);
		}

		// §8.2.1.3: Pre-pass — create IC shells so forward-references resolve. §8.4.7 gives a
		// library the same <module_element>* a transformation has, so a typedef is freed of its
		// position here as it is there
		reportDuplicateTypeDeclarations(ctx.moduleElement());
		preCreateIntermediateClassShells(ctx.moduleElement(), library);
		preRegisterTypedefs(ctx.moduleElement());
		collectOperationSignatures(ctx.moduleElement());

		// Module elements
		for (QvtOParser.ModuleElementContext elemCtx : ctx.moduleElement()) {
			processModuleElement(elemCtx, library);
		}

		// Resolve deferred mapping extensions (disjuncts, inherits, merges)
		resolvePendingExtensions(library);
		resolvePendingExtentLocations(library);

		return library;
	}

	// ==================== Import + Modeltype ====================

	@Override
	public ModuleImport visitQvtoImportDecl(QvtOParser.QvtoImportDeclContext ctx) {
		ModuleImport imp = QVTO.createModuleImport();
		imp.setKind(ImportKind.ACCESS);
		recordImportPosition(imp, ctx);
		// Store qualified name as stub library for link-time resolution
		String qualifiedName = qualifiedNameText(ctx.qualifiedName());
		Library stub = QVTO.createLibrary();
		stub.setName(qualifiedName);
		markAsLinkerStub(stub);
		imp.setImportedModule(stub);
		// §8.4: from ... import name1, name2 — selective import
		if (ctx.importedNameList() != null) {
			var nameList = ctx.importedNameList();
			// '*' means import all — leave importedNames empty
			if (nameList.getChildCount() > 0 && !"*".equals(nameList.getChild(0).getText())) {
				for (QvtOParser.QvtoIdentifierContext idCtx : nameList.qvtoIdentifier()) {
					imp.getImportedNames().add(QvtoExpressionBuilder.qvtoIdentifierText(idCtx));
				}
			}
		}
		return imp;
	}

	@Override
	public ModelType visitModeltypeDecl(QvtOParser.ModeltypeDeclContext ctx) {
		ModelType modelType = QVTO.createModelType();
		modelType.setName(QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier()));
		// §8.2.1.6: "A model type is defined as a subclass of Class", so its name is a type name
		// as well as a qualifier — §8.1.21 declares a variable with one
		declaredModelTypes.putIfAbsent(modelType.getName(), modelType);

		// Conformance kind from STRING_LITERAL or DOUBLE_QUOTED_STRING (e.g., "strict", "effective")
		if (ctx.STRING_LITERAL() != null) {
			String text = ctx.STRING_LITERAL().getText();
			modelType.setConformanceKind(text.substring(1, text.length() - 1));
		} else if (ctx.DOUBLE_QUOTED_STRING() != null) {
			String text = ctx.DOUBLE_QUOTED_STRING().getText();
			modelType.setConformanceKind(text.substring(1, text.length() - 1));
		} else {
			// §8.2.1.6: "The default value is effective" (#337)
			modelType.setConformanceKind("effective");
		}

		// Package references: resolve metamodel packages
		for (QvtOParser.PackageRefContext refCtx : ctx.packageRefList().packageRef()) {
			EPackage resolvedPkg = resolvePackageRef(refCtx);
			if (resolvedPkg != null) {
				modelType.getMetamodel().add(resolvedPkg);
				declaredPackages.add(resolvedPkg);
				// §8.2.1.6: the name declared here qualifies the types of this metamodel (#442)
				modelTypes.computeIfAbsent(modelType.getName(), name -> new ArrayList<>()).add(resolvedPkg);
			} else {
				// §8.2.1.6: ModelType.metamodel is [1..*] — a model type without a
				// metamodel is not a well-formed AST, so this cannot pass silently (#66)
				diagnostics.add(new ParseDiagnostic(
						"Failed to resolve metamodel (" + refCtx.getText() + ")",
						refCtx.getStart().getLine(), refCtx.getStart().getCharPositionInLine()));
			}
		}

		// §8.2.1.6: Additional conditions from where clause
		if (ctx.modeltypeWhere() != null) {
			for (QvtOParser.ExpressionContext exprCtx : ctx.modeltypeWhere().expression()) {
				OclExpression condition = (OclExpression) expressionBuilder.visit(exprCtx);
				if (condition != null) {
					modelType.getAdditionalCondition().add(condition);
				}
			}
		}

		return modelType;
	}

	// ==================== Module Elements ====================

	private void processModuleElement(QvtOParser.ModuleElementContext ctx, Module module) {
		// Module extends EPackage, so operations are stored on an internal EClass
		// named after the module. This is the standard pattern for QVT-O.
		EClass moduleClass = getOrCreateModuleClass(module);

		if (ctx.mappingDef() != null) {
			MappingOperation mapping = visitMappingDef(ctx.mappingDef());
			moduleClass.getEOperations().add(mapping);
		} else if (ctx.helperDef() != null) {
			Helper helper = visitHelperDef(ctx.helperDef());
			moduleClass.getEOperations().add(helper);
		} else if (ctx.queryDef() != null) {
			Helper query = visitQueryDef(ctx.queryDef());
			moduleClass.getEOperations().add(query);
		} else if (ctx.constructorDef() != null) {
			Constructor constructor = visitConstructorDef(ctx.constructorDef());
			moduleClass.getEOperations().add(constructor);
		} else if (ctx.entryDef() != null) {
			EntryOperation entry = visitEntryDef(ctx.entryDef());
			moduleClass.getEOperations().add(entry);
			module.setEntry(entry);
		} else if (ctx.propertyDecl() != null) {
			processPropertyDecl(ctx.propertyDecl(), module);
		} else if (ctx.intermediateClassDef() != null) {
			processIntermediateClass(ctx.intermediateClassDef(), module);
		} else if (ctx.exceptionDef() != null) {
			processExceptionDef(ctx.exceptionDef(), module);
		} else if (ctx.datatypeDef() != null) {
			processDatatypeDef(ctx.datatypeDef(), module);
		} else if (ctx.primitiveDef() != null) {
			processPrimitiveDef(ctx.primitiveDef(), module);
		} else if (ctx.enumDef() != null) {
			processEnumDef(ctx.enumDef(), module, null);
		} else if (ctx.metamodelDef() != null) {
			processMetamodelDef(ctx.metamodelDef(), module);
		} else if (ctx.tagDecl() != null) {
			EAnnotation tag = buildTag(ctx.tagDecl());
			if (tag != null) {
				module.getOwnedTag().add(tag);
			}
		} else if (ctx.typedefDecl() != null) {
			// Typedef: store as owned variable or classifier on module
			visitTypedefDecl(ctx.typedefDecl());
		} else if (ctx.accessDecl() != null) {
			processAccessDecl(ctx.accessDecl(), module);
		}
	}

	// ==================== Mapping ====================

	@Override
	public MappingOperation visitMappingDef(QvtOParser.MappingDefContext ctx) {
		MappingOperation mapping = QVTO.createMappingOperation();

		// Qualifiers
		for (QvtOParser.QualifierContext qCtx : ctx.qualifier()) {
			applyOperationQualifier(mapping, qCtx.getText());
		}

		// Direction kind
		if (ctx.directionKind() != null) {
			// Direction on the mapping itself (rare, but valid)
		}

		// Scoped name: may include context type (Type::mappingName)
		String fullName = expressionBuilder.scopedNameText(ctx.scopedName());
		String mappingName = fullName;
		int colonIdx = fullName.lastIndexOf("::");
		if (colonIdx >= 0) {
			mappingName = fullName.substring(colonIdx + 2);
		}
		mapping.setName(mappingName);

		// Context parameter — resolve type from scoped name
		EClassifier contextType = expressionBuilder.resolveContextType(ctx.scopedName());
		if (contextType != null) {
			VarParameter ctxParam = QVTO.createVarParameter();
			ctxParam.setName("self");
			setParameterType(ctxParam, contextType);
			mapping.setContext(ctxParam);
		}

		// Signature: parameters and result
		QvtOParser.MappingSignatureContext sigCtx = ctx.mappingSignature();
		buildSignature(mapping, sigCtx);

		// Set up environment for body
		QvtoEnvironment savedEnv = this.environment;
		setupOperationEnvironment(mapping);

		// Collect mapping extensions for deferred resolution (after all operations are parsed)
		for (QvtOParser.MappingExtensionContext extCtx : ctx.mappingExtension()) {
			if (extCtx.mappingExtensionKind() != null) {
				String kind = extCtx.mappingExtensionKind().getText();
				for (QvtOParser.ScopedNameContext nameCtx : extCtx.scopedNameList().scopedName()) {
					String refName = expressionBuilder.scopedNameText(nameCtx);
					pendingExtensions.add(new PendingExtension(mapping, kind, refName));
				}
			} else if (extCtx.scopedName() != null) {
				// §8.4.7: <mapping_refinement> ::= 'refines' <scoped_identifier>
				// Store as EAnnotation for engine-level resolution (D40).
				// The engine resolves this to MappingOperation.refinedRelation : Rule
				// when the QVT-R transformation is loaded via QvtdEngine.
				String refName = expressionBuilder.scopedNameText(extCtx.scopedName());
				EAnnotation ann = EcoreFactory.eINSTANCE.createEAnnotation();
				ann.setSource(REFINES_ANNOTATION);
				ann.getDetails().put("refinedRelation", refName);
				mapping.getEAnnotations().add(ann);
			}
		}

		// When clause — §8.4: guardBlock with expression list (';' as separator)
		if (ctx.whenClause() != null) {
			for (QvtOParser.ExpressionContext exprCtx : ctx.whenClause().guardBlock().expression()) {
				OclExpression whenExpr = (OclExpression) expressionBuilder.visit(exprCtx);
				if (whenExpr != null) {
					mapping.getWhen().add(whenExpr);
				}
			}
		}

		// Where clause — §8.4: guardBlock with expression list
		if (ctx.whereClause() != null) {
			for (QvtOParser.ExpressionContext exprCtx : ctx.whereClause().guardBlock().expression()) {
				OclExpression whereExpr = (OclExpression) expressionBuilder.visit(exprCtx);
				if (whereExpr != null) {
					// where has single expression slot
					mapping.setWhere(whereExpr);
					break;
				}
			}
		}

		// Mapping body (optional for mapping declarations §8.4 S.168)
		if (ctx.mappingBody() != null) {
			MappingBody body = buildMappingBody(ctx.mappingBody());
			mapping.setBody(body);
		}

		this.environment = savedEnv;
		updateExpressionBuilder();
		return mapping;
	}

	private MappingBody buildMappingBody(QvtOParser.MappingBodyContext ctx) {
		MappingBody body = QVTO.createMappingBody();

		// §8.2.1.17: the init section runs before the result is instantiated, so an unqualified
		// name there is none of its properties — it is the parameter or the variable it names
		if (ctx.initSection() != null) {
			for (OclExpression expr : expressionBuilder.blockContents(ctx.initSection().block())) {
				body.getInitSection().add(expr);
			}
		}

		// §8.1.6: "population { object result : T { … } }" is the long form of a mapping body, and
		// the end section populates that same result (#497)
		expressionBuilder.populating(environment.lookup("result").orElse(null), () -> {
			// Population section (main body between init and end)
			if (ctx.populationSection() != null) {
				// §8.2.1.19: Explicit population keyword — content goes into body.content
				for (OclExpression expr : expressionBuilder.blockContents(ctx.populationSection().block())) {
					body.getContent().add(expr);
				}
			} else if (ctx.statementList() != null) {
				for (QvtOParser.StatementContext stmtCtx : ctx.statementList().statement()) {
					OclExpression expr = expressionBuilder.buildStatement(stmtCtx);
					if (expr != null) {
						body.getContent().add(expr);
					}
				}
			}

			// End section
			if (ctx.endSection() != null) {
				for (OclExpression expr : expressionBuilder.blockContents(ctx.endSection().block())) {
					body.getEndSection().add(expr);
				}
			}
		});

		return body;
	}

	// ==================== Helper / Query ====================

	@Override
	public Helper visitHelperDef(QvtOParser.HelperDefContext ctx) {
		Helper helper = QVTO.createHelper();
		helper.setIsQuery(false);

		for (QvtOParser.QualifierContext qCtx : ctx.qualifier()) {
			applyOperationQualifier(helper, qCtx.getText());
		}

		setOperationNameAndContext(helper, ctx.scopedName());

		// Signature
		buildSimpleSignature(helper, ctx.simpleSignature());

		// Results: a type, a named result, or several — "When more than one result is declared in
		// the signature of a helper operation … returns a tuple" (§8.2.1.12, #346)
		if (ctx.resultList() != null) {
			buildResults(helper, ctx.resultList());
		}

		// Body
		QvtoEnvironment savedEnv = this.environment;
		setupOperationEnvironment(helper);

		if (ctx.block() != null) {
			OperationBody body = QVTO.createOperationBody();
			for (OclExpression expr : expressionBuilder.blockContents(ctx.block())) {
				body.getContent().add(expr);
			}
			helper.setBody(body);
		} else if (ctx.expression() != null) {
			OperationBody body = QVTO.createOperationBody();
			OclExpression expr = (OclExpression) expressionBuilder.visit(ctx.expression());
			body.getContent().add(expr);
			helper.setBody(body);
		}

		this.environment = savedEnv;
		updateExpressionBuilder();
		return helper;
	}

	@Override
	public Helper visitQueryDef(QvtOParser.QueryDefContext ctx) {
		Helper query = QVTO.createHelper();
		query.setIsQuery(true);

		for (QvtOParser.QualifierContext qCtx : ctx.qualifier()) {
			applyOperationQualifier(query, qCtx.getText());
		}

		setOperationNameAndContext(query, ctx.scopedName());

		buildSimpleSignature(query, ctx.simpleSignature());

		// §8.4: query supports resultList (single or multi-result)
		buildResults(query, ctx.resultList());

		QvtoEnvironment savedEnv = this.environment;
		setupOperationEnvironment(query);

		if (ctx.block() != null) {
			OperationBody body = QVTO.createOperationBody();
			for (OclExpression expr : expressionBuilder.blockContents(ctx.block())) {
				body.getContent().add(expr);
			}
			query.setBody(body);
		} else if (ctx.expression() != null) {
			OperationBody body = QVTO.createOperationBody();
			OclExpression expr = (OclExpression) expressionBuilder.visit(ctx.expression());
			body.getContent().add(expr);
			query.setBody(body);
		}

		this.environment = savedEnv;
		updateExpressionBuilder();
		return query;
	}

	/** The result parameters of a helper or query: named, or the implicit 'result'. */
	private void buildResults(ImperativeOperation operation, QvtOParser.ResultListContext resultList) {
		for (QvtOParser.ResultParamContext rCtx : resultList.resultParam()) {
			VarParameter resultParam = QVTO.createVarParameter();
			if (rCtx instanceof QvtOParser.NamedResultContext named) {
				resultParam.setName(QvtoExpressionBuilder.qvtoIdentifierText(
						named.qvtoIdentifier()));
				EClassifier type = expressionBuilder.resolveTypeExpression(named.typeSpec().typeExpression());
				if (type != null) {
					setParameterType(resultParam, type);
				}
			} else if (rCtx instanceof QvtOParser.UnnamedResultContext unnamed) {
				resultParam.setName("result");
				EClassifier type = expressionBuilder.resolveTypeExpression(unnamed.typeSpec().typeExpression());
				if (type != null) {
					setParameterType(resultParam, type);
				}
			}
			operation.getResult().add(resultParam);
		}
	}

	// ==================== Constructor ====================

	@Override
	public Constructor visitConstructorDef(QvtOParser.ConstructorDefContext ctx) {
		Constructor constructor = QVTO.createConstructor();

		// §8.4.7: <qualifier>* 'constructor' ...
		for (QvtOParser.QualifierContext qCtx : ctx.qualifier()) {
			applyOperationQualifier(constructor, qCtx.getText());
		}

		setOperationNameAndContext(constructor, ctx.scopedName());

		buildSimpleSignature(constructor, ctx.simpleSignature());

		if (ctx.block() != null) {
			QvtoEnvironment savedEnv = this.environment;
			setupOperationEnvironment(constructor);

			// §8.2.1.13: a constructor body populates the object it constructs, which is bound
			// to 'result' (#497)
			var body = QVTO.createConstructorBody();
			expressionBuilder.populating(environment.lookup("result").orElse(null), () -> {
				for (OclExpression expr : expressionBuilder.blockContents(ctx.block())) {
					body.getContent().add(expr);
				}
			});
			constructor.setBody(body);

			this.environment = savedEnv;
			updateExpressionBuilder();
		}
		return constructor;
	}

	// ==================== Entry ====================

	@Override
	public EntryOperation visitEntryDef(QvtOParser.EntryDefContext ctx) {
		EntryOperation entry = QVTO.createEntryOperation();
		entry.setName("main");

		if (ctx.simpleSignature() != null) {
			buildSimpleSignature(entry, ctx.simpleSignature());
		}

		QvtoEnvironment savedEnv = this.environment;
		setupOperationEnvironment(entry);

		// main(); declares the entry without a body (§8.4 <entry>, #346)
		OperationBody body = QVTO.createOperationBody();
		if (ctx.block() != null) {
			for (OclExpression expr : expressionBuilder.blockContents(ctx.block())) {
				body.getContent().add(expr);
			}
		}
		entry.setBody(body);

		this.environment = savedEnv;
		updateExpressionBuilder();
		return entry;
	}

	// ==================== Property ====================

	private void processPropertyDecl(QvtOParser.PropertyDeclContext ctx, Module module) {
		if (ctx.getChild(0).getText().equals("intermediate")) {
			// intermediate property Type::propName : Type
			ContextualProperty prop = QVTO.createContextualProperty();

			String fullName = expressionBuilder.scopedNameText(ctx.scopedName());
			int colonIdx = fullName.lastIndexOf("::");
			if (colonIdx >= 0) {
				String contextTypeName = fullName.substring(0, colonIdx);
				String propName = fullName.substring(colonIdx + 2);
				prop.setName(propName);
				// Resolve context type
				EClassifier ctxType = expressionBuilder.resolveClassifier(
						List.of(contextTypeName.split("::")));
				if (ctxType instanceof EClass ec) {
					prop.setContext(ec);
				}
			} else {
				prop.setName(fullName);
			}

			EClassifier type = expressionBuilder.resolveTypeExpression(ctx.typeExpression());
			if (type != null) {
				setFeatureType(prop, type);
			}

			if (ctx.expression() != null) {
				prop.setInitExpression((OclExpression) expressionBuilder.visit(ctx.expression()));
			}

			if (module instanceof OperationalTransformation ot) {
				ot.getIntermediateProperty().add(prop);
			} else {
				moduleIntermediateAnnotation(module).getContents().add(prop);
			}
		} else if (ctx.getChild(0).getText().equals("configuration")) {
			// configuration property
			EAttribute configProp = EcoreFactory.eINSTANCE.createEAttribute();
			configProp.setName(QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier()));

			// §8.2.1.1: a configuration property's value is given at execution time, so its type
			// has to be one a configuration can carry — a data type, which the primitive types
			// and the enumerations of a metamodel are. The declared type used to be resolved and
			// then overwritten with EString, whatever the script said (#503)
			EClassifier declaredType = expressionBuilder.resolveTypeExpression(ctx.typeExpression());
			EClassifier configType = configPropertyType(declaredType);
			if (configType != null) {
				configProp.setEType(configType);
			} else if (declaredType != null) {
				diagnostics.add(new ParseDiagnostic("configuration property '" + configProp.getName()
						+ "' is declared '" + typeExpressionText(ctx.typeExpression()) + "', which a"
						+ " configuration cannot carry: a configuration property is a String, Integer,"
						+ " Real or Boolean, an enumeration, or another data type of a metamodel"
						+ " (§8.2.1.1)",
						ctx.getStart().getLine(), ctx.getStart().getCharPositionInLine()));
			}

			// §8.4.7: <declarator> ::= <scoped_identifier> ':' <typespec> <init_part>?, and a
			// configuration property is declared by a <declarator> like any other. The
			// expression was parsed and dropped, so the property was simply unset when the
			// context supplied no value for it (#443). It is kept beside the property, which
			// the module only references (§8.2.1.1, configProperty is no composition).
			if (ctx.expression() != null) {
				EAnnotation init = EcoreFactory.eINSTANCE.createEAnnotation();
				init.setSource(QvtoParserSupport.CONFIG_INIT_ANNOTATION);
				init.getContents().add((OclExpression) expressionBuilder.visit(ctx.expression()));
				configProp.getEAnnotations().add(init);
			}

			module.getConfigProperty().add(configProp);
		} else {
			// §8.1.18: module-level property (non-configuration, non-intermediate)
			// Supports typed (property x : T = expr;) and untyped (property x = expr;) forms
			// Store as Variable in module.ownedVariable for evaluation at startup
			Variable moduleProp = OCL.createVariable();
			moduleProp.setName(QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier()));

			// Set type if explicitly declared (typed form)
			if (ctx.typeExpression() != null) {
				EClassifier type = expressionBuilder.resolveTypeExpression(ctx.typeExpression());
				if (type != null) {
					moduleProp.setType(type);
				}
			}

			if (ctx.expression() != null) {
				moduleProp.setOwnedInit(
						(OclExpression) expressionBuilder.visit(ctx.expression()));
			}

			module.getOwnedVariable().add(moduleProp);
		}
	}

	// ==================== Intermediate Class ====================

	/**
	 * The module elements standing beside this transformation at unit level, once per unit: they
	 * are the transformation's own, so its pre-passes have to see them (§8.4.7, #499).
	 */
	private List<QvtOParser.ModuleElementContext> unitLevelElementsBeside(
			QvtOParser.TransformationDefContext ctx) {
		if (unitElementsPrePassed || ctx.getParent() == null
				|| !(ctx.getParent().getParent() instanceof QvtOParser.CompilationUnitContext unit)) {
			return List.of();
		}
		unitElementsPrePassed = true;
		List<QvtOParser.ModuleElementContext> elements = new ArrayList<>();
		for (QvtOParser.UnitElementContext elemCtx : unit.unitElement()) {
			if (elemCtx.moduleElement() != null) {
				elements.add(elemCtx.moduleElement());
			}
		}
		return elements;
	}

	/**
	 * §8.4.8.1: a type name is resolved against "a type definition existing at the level of the
	 * current module", and "if the resolution rule provides more than one result, the
	 * specification is erroneous". Two type definitions of one name in one module are two
	 * results (#501).
	 */
	private void reportDuplicateTypeDeclarations(List<QvtOParser.ModuleElementContext> elements) {
		Map<String, QvtOParser.ModuleElementContext> declared = new LinkedHashMap<>();
		for (QvtOParser.ModuleElementContext element : elements) {
			String name = declaredTypeName(element);
			if (name == null) {
				continue;
			}
			QvtOParser.ModuleElementContext first = declared.putIfAbsent(name, element);
			if (first != null) {
				diagnostics.add(new ParseDiagnostic("'" + name + "' is declared twice at the level"
						+ " of this module, first at line " + first.getStart().getLine()
						+ ": a type name that resolves to more than one definition is erroneous"
						+ " (§8.4.8.1)",
						element.getStart().getLine(), element.getStart().getCharPositionInLine()));
			}
		}
	}

	/** The type name a module element declares, or {@code null} if it declares none. */
	private static String declaredTypeName(QvtOParser.ModuleElementContext element) {
		QvtOParser.QvtoIdentifierContext identifier = null;
		if (element.intermediateClassDef() != null) {
			identifier = element.intermediateClassDef().qvtoIdentifier();
		} else if (element.exceptionDef() != null) {
			identifier = element.exceptionDef().qvtoIdentifier();
		} else if (element.datatypeDef() != null) {
			identifier = element.datatypeDef().qvtoIdentifier();
		} else if (element.primitiveDef() != null) {
			identifier = element.primitiveDef().qvtoIdentifier();
		} else if (element.enumDef() != null) {
			identifier = element.enumDef().qvtoIdentifier();
		} else if (element.typedefDecl() != null) {
			identifier = element.typedefDecl().qvtoIdentifier();
		}
		return identifier == null ? null : QvtoExpressionBuilder.qvtoIdentifierText(identifier);
	}

	/**
	 * §8.2.1.3: Pre-pass — creates empty EClass shells for all intermediate classes
	 * in the given module elements, so that forward-references between ICs resolve.
	 */
	private void preCreateIntermediateClassShells(
			List<QvtOParser.ModuleElementContext> elements, Module module) {
		EPackage intermPkg = null;
		for (QvtOParser.ModuleElementContext elemCtx : elements) {
			String name = null;
			boolean isDataType = false;

			if (elemCtx.intermediateClassDef() != null) {
				name = QvtoExpressionBuilder.qvtoIdentifierText(
						elemCtx.intermediateClassDef().qvtoIdentifier());
			} else if (elemCtx.exceptionDef() != null) {
				name = QvtoExpressionBuilder.qvtoIdentifierText(
						elemCtx.exceptionDef().qvtoIdentifier());
			} else if (elemCtx.datatypeDef() != null) {
				name = QvtoExpressionBuilder.qvtoIdentifierText(
						elemCtx.datatypeDef().qvtoIdentifier());
				isDataType = true;
			} else if (elemCtx.primitiveDef() != null) {
				name = QvtoExpressionBuilder.qvtoIdentifierText(
						elemCtx.primitiveDef().qvtoIdentifier());
				isDataType = true;
			} else if (elemCtx.enumDef() != null) {
				name = QvtoExpressionBuilder.qvtoIdentifierText(
						elemCtx.enumDef().qvtoIdentifier());
				isDataType = true; // EEnum is an EDataType
			} else if (elemCtx.metamodelDef() != null) {
				// Pre-create shells for classifiers inside metamodel block
				if (intermPkg == null) {
					intermPkg = getOrCreateIntermediatePackage(module);
				}
				preCreateMetamodelShells(elemCtx.metamodelDef(), intermPkg);
			}

			if (name != null) {
				if (intermPkg == null) {
					intermPkg = getOrCreateIntermediatePackage(module);
				}
				// Only create if not already present (idempotent)
				if (intermPkg.getEClassifier(name) == null) {
					if (isDataType) {
						EDataType shell = EcoreFactory.eINSTANCE.createEDataType();
						shell.setName(name);
						shell.setInstanceClassName("java.lang.Object");
						intermPkg.getEClassifiers().add(shell);
					} else {
						EClass shell = EcoreFactory.eINSTANCE.createEClass();
						shell.setName(name);
						intermPkg.getEClassifiers().add(shell);
					}
				}
				// §8.4.8.1: "First, a type definition existing at the level of the current module
				// … is searched" — before the model types (#346). A class keeps its shell; a data
				// type's shell is replaced later, and is found through its package
				if (!isDataType) {
					localTypes.putIfAbsent(name, intermPkg.getEClassifier(name));
				}
			}
		}
	}

	/**
	 * §8.4.6: Pre-creates classifier shells inside a metamodel/package block.
	 */
	private void preCreateMetamodelShells(QvtOParser.MetamodelDefContext ctx, EPackage parentPkg) {
		String pkgName = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());
		EPackage metaPkg = (EPackage) parentPkg.getESubpackages().stream()
				.filter(p -> pkgName.equals(p.getName()))
				.findFirst().orElse(null);
		if (metaPkg == null) {
			metaPkg = EcoreFactory.eINSTANCE.createEPackage();
			metaPkg.setName(pkgName);
			metaPkg.setNsPrefix(pkgName);
			metaPkg.setNsURI(parentPkg.getNsURI() + "/" + pkgName);
			parentPkg.getESubpackages().add(metaPkg);
		}
		declaredPackages.add(metaPkg);
		for (QvtOParser.MetamodelElementContext elemCtx : ctx.metamodelElement()) {
			String name = null;
			boolean isDataType = false;
			if (elemCtx.intermediateClassDef() != null) {
				name = QvtoExpressionBuilder.qvtoIdentifierText(
						elemCtx.intermediateClassDef().qvtoIdentifier());
			} else if (elemCtx.exceptionDef() != null) {
				name = QvtoExpressionBuilder.qvtoIdentifierText(
						elemCtx.exceptionDef().qvtoIdentifier());
			} else if (elemCtx.datatypeDef() != null) {
				name = QvtoExpressionBuilder.qvtoIdentifierText(
						elemCtx.datatypeDef().qvtoIdentifier());
				isDataType = true;
			} else if (elemCtx.primitiveDef() != null) {
				name = QvtoExpressionBuilder.qvtoIdentifierText(
						elemCtx.primitiveDef().qvtoIdentifier());
				isDataType = true;
			} else if (elemCtx.enumDef() != null) {
				name = QvtoExpressionBuilder.qvtoIdentifierText(
						elemCtx.enumDef().qvtoIdentifier());
				isDataType = true;
			}
			if (name != null && metaPkg.getEClassifier(name) == null) {
				if (isDataType) {
					EDataType shell = EcoreFactory.eINSTANCE.createEDataType();
					shell.setName(name);
					shell.setInstanceClassName("java.lang.Object");
					metaPkg.getEClassifiers().add(shell);
				} else {
					EClass shell = EcoreFactory.eINSTANCE.createEClass();
					shell.setName(name);
					metaPkg.getEClassifiers().add(shell);
				}
			}
		}
	}

	private void processIntermediateClass(QvtOParser.IntermediateClassDefContext ctx,
			Module module) {
		String className = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());
		EPackage intermPkg = getOrCreateIntermediatePackage(module);

		// Retrieve existing shell created in pre-pass
		EClass intermediateClass = (EClass) intermPkg.getEClassifier(className);
		if (intermediateClass == null) {
			// Fallback: create if pre-pass was not run (defensive)
			intermediateClass = EcoreFactory.eINSTANCE.createEClass();
			intermediateClass.setName(className);
			intermPkg.getEClassifiers().add(intermediateClass);
		}

		intermediateClass.setAbstract(isAbstract(ctx));

		// Resolve intermediate class supertypes (extends clause)
		if (ctx.typeList() != null) {
			for (QvtOParser.TypeExpressionContext typeCtx : ctx.typeList().typeExpression()) {
				EClassifier resolved = expressionBuilder.resolveTypeExpression(typeCtx);
				if (resolved instanceof EClass superClass) {
					intermediateClass.getESuperTypes().add(superClass);
				}
			}
		}

		// Features: properties and operations (§8.4 <classifier_feature>)
		for (QvtOParser.ClassifierFeatureContext featureCtx : ctx.classifierFeature()) {
			if (featureCtx.simpleSignature() != null) {
				processClassifierOperation(featureCtx, intermediateClass);
			} else {
				processClassifierFeature(featureCtx, intermediateClass);
			}
		}

		if (module instanceof OperationalTransformation ot) {
			ot.getIntermediateClass().add(intermediateClass);
		} else if ("intermediate".equals(ctx.getChild(0).getText())) {
			moduleIntermediateAnnotation(module).getReferences().add(intermediateClass);
		}
	}

	/**
	 * §8.4: Processes an exception classifier declaration.
	 * Creates an EClass in the intermediate package, annotated as exception.
	 * Like Eclipse QVT-O: exception classes can have features and extends.
	 */
	private void processExceptionDef(QvtOParser.ExceptionDefContext ctx, Module module) {
		String className = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());
		EPackage intermPkg = getOrCreateIntermediatePackage(module);

		// Retrieve existing shell created in pre-pass
		EClass exceptionClass = (EClass) intermPkg.getEClassifier(className);
		if (exceptionClass == null) {
			exceptionClass = EcoreFactory.eINSTANCE.createEClass();
			exceptionClass.setName(className);
			intermPkg.getEClassifiers().add(exceptionClass);
		}

		// Mark as exception via annotation (like Eclipse: ExceptionDefCS)
		EAnnotation kindAnn = EcoreFactory.eINSTANCE.createEAnnotation();
		kindAnn.setSource("fennec:intermediate:kind");
		kindAnn.getDetails().put("exception", "true");
		exceptionClass.getEAnnotations().add(kindAnn);

		// Resolve supertypes (extends clause)
		if (ctx.typeList() != null) {
			for (QvtOParser.TypeExpressionContext typeCtx : ctx.typeList().typeExpression()) {
				EClassifier resolved = expressionBuilder.resolveTypeExpression(typeCtx);
				if (resolved instanceof EClass superClass) {
					exceptionClass.getESuperTypes().add(superClass);
				}
			}
		}
		// §8.3.1.4: Exception is "the base class of all exceptions" — exception E; extends it, and
		// so carries its reason (#340)
		if (exceptionClass.getESuperTypes().isEmpty()
				&& QvtoStandardLibraryTypes.lookup("Exception") instanceof EClass base) {
			exceptionClass.getESuperTypes().add(base);
		}

		// Features: properties and operations
		for (QvtOParser.ClassifierFeatureContext featureCtx : ctx.classifierFeature()) {
			if (featureCtx.simpleSignature() != null) {
				processClassifierOperation(featureCtx, exceptionClass);
			} else {
				processClassifierFeature(featureCtx, exceptionClass);
			}
		}

		if (module instanceof OperationalTransformation ot) {
			ot.getIntermediateClass().add(exceptionClass);
		}
	}

	/**
	 * §8.4: Processes a datatype classifier declaration.
	 * Creates an EClass (with features) in the intermediate package, annotated as datatype.
	 */
	private void processDatatypeDef(QvtOParser.DatatypeDefContext ctx, Module module) {
		String className = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());
		EPackage intermPkg = getOrCreateIntermediatePackage(module);

		// Datatype with features is modeled as EClass (like intermediate class)
		EClassifier existing = intermPkg.getEClassifier(className);
		EClass datatypeClass;
		if (existing instanceof EClass ec) {
			datatypeClass = ec;
		} else {
			// Pre-pass may have created EDataType, replace with EClass if features exist
			if (existing != null) {
				intermPkg.getEClassifiers().remove(existing);
			}
			datatypeClass = EcoreFactory.eINSTANCE.createEClass();
			datatypeClass.setName(className);
			intermPkg.getEClassifiers().add(datatypeClass);
		}

		// Mark as datatype via annotation
		EAnnotation kindAnn = EcoreFactory.eINSTANCE.createEAnnotation();
		kindAnn.setSource("fennec:intermediate:kind");
		kindAnn.getDetails().put("datatype", "true");
		datatypeClass.getEAnnotations().add(kindAnn);

		// Features
		for (QvtOParser.ClassifierFeatureContext featureCtx : ctx.classifierFeature()) {
			if (featureCtx.simpleSignature() != null) {
				processClassifierOperation(featureCtx, datatypeClass);
			} else {
				processClassifierFeature(featureCtx, datatypeClass);
			}
		}

		if (module instanceof OperationalTransformation ot) {
			ot.getIntermediateClass().add(datatypeClass);
		}
	}

	/**
	 * §8.4: Processes a primitive type declaration.
	 * Creates an EDataType in the intermediate package, annotated as primitive.
	 */
	private void processPrimitiveDef(QvtOParser.PrimitiveDefContext ctx, Module module) {
		String typeName = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());
		EPackage intermPkg = getOrCreateIntermediatePackage(module);

		// Retrieve existing shell or create new
		EClassifier existing = intermPkg.getEClassifier(typeName);
		EDataType primitiveType;
		if (existing instanceof EDataType dt) {
			primitiveType = dt;
		} else {
			if (existing != null) {
				intermPkg.getEClassifiers().remove(existing);
			}
			primitiveType = EcoreFactory.eINSTANCE.createEDataType();
			primitiveType.setName(typeName);
			primitiveType.setInstanceClassName("java.lang.Object");
			intermPkg.getEClassifiers().add(primitiveType);
		}

		// Mark as primitive via annotation
		EAnnotation kindAnn = EcoreFactory.eINSTANCE.createEAnnotation();
		kindAnn.setSource("fennec:intermediate:kind");
		kindAnn.getDetails().put("primitive", "true");
		primitiveType.getEAnnotations().add(kindAnn);
	}

	/**
	 * §8.4.6: Processes an enum classifier declaration.
	 * Creates an EEnum with EEnumLiterals in the target package.
	 *
	 * @param targetPkg if non-null, use this package; otherwise use intermediate package
	 */
	private void processEnumDef(QvtOParser.EnumDefContext ctx, Module module, EPackage targetPkg) {
		String enumName = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());
		EPackage pkg = targetPkg != null ? targetPkg : getOrCreateIntermediatePackage(module);

		// Retrieve existing shell or create new
		EClassifier existing = pkg.getEClassifier(enumName);
		EEnum eenum;
		if (existing instanceof EEnum ee) {
			eenum = ee;
		} else {
			if (existing != null) {
				pkg.getEClassifiers().remove(existing);
			}
			eenum = EcoreFactory.eINSTANCE.createEEnum();
			eenum.setName(enumName);
			pkg.getEClassifiers().add(eenum);
		}

		// Process literals
		if (ctx.enumLiteralList() != null) {
			int ordinal = 0;
			for (QvtOParser.EnumLiteralContext litCtx : ctx.enumLiteralList().enumLiteral()) {
				String litName;
				if (litCtx.STRING_LITERAL() != null) {
					String raw = litCtx.STRING_LITERAL().getText();
					litName = raw.substring(1, raw.length() - 1);
				} else if (litCtx.DOUBLE_QUOTED_STRING() != null) {
					String raw = litCtx.DOUBLE_QUOTED_STRING().getText();
					litName = raw.substring(1, raw.length() - 1);
				} else {
					litName = QvtoExpressionBuilder.qvtoIdentifierText(litCtx.qvtoIdentifier());
				}
				EEnumLiteral literal = EcoreFactory.eINSTANCE.createEEnumLiteral();
				literal.setName(litName);
				literal.setValue(ordinal++);
				eenum.getELiterals().add(literal);
			}
		}
	}

	/**
	 * §8.4.6: Processes a metamodel/package block declaration.
	 * Creates a sub-EPackage and processes classifier elements inside it.
	 */
	private void processMetamodelDef(QvtOParser.MetamodelDefContext ctx, Module module) {
		String pkgName = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());
		EPackage intermPkg = getOrCreateIntermediatePackage(module);

		// Find or create the sub-package
		EPackage metaPkg = intermPkg.getESubpackages().stream()
				.filter(p -> pkgName.equals(p.getName()))
				.findFirst().orElse(null);
		if (metaPkg == null) {
			metaPkg = EcoreFactory.eINSTANCE.createEPackage();
			metaPkg.setName(pkgName);
			metaPkg.setNsPrefix(pkgName);
			metaPkg.setNsURI(intermPkg.getNsURI() + "/" + pkgName);
			intermPkg.getESubpackages().add(metaPkg);
		}

		// A metamodel declared in the unit is in the unit's scope (QVT v1.3 §8.1.5, #158); it
		// is not registered anywhere — the declaration is the scope
		declaredPackages.add(metaPkg);

		// Process each metamodel element
		for (QvtOParser.MetamodelElementContext elemCtx : ctx.metamodelElement()) {
			if (elemCtx.intermediateClassDef() != null) {
				processIntermediateClassInPackage(elemCtx.intermediateClassDef(), module, metaPkg);
			} else if (elemCtx.exceptionDef() != null) {
				processExceptionDefInPackage(elemCtx.exceptionDef(), module, metaPkg);
			} else if (elemCtx.datatypeDef() != null) {
				processDatatypeDefInPackage(elemCtx.datatypeDef(), module, metaPkg);
			} else if (elemCtx.primitiveDef() != null) {
				processPrimitiveDefInPackage(elemCtx.primitiveDef(), metaPkg);
			} else if (elemCtx.enumDef() != null) {
				processEnumDef(elemCtx.enumDef(), module, metaPkg);
			} else if (elemCtx.tagDecl() != null) {
				EAnnotation tag = buildTag(elemCtx.tagDecl());
				if (tag != null) {
					module.getOwnedTag().add(tag);
				}
			}
		}
	}

	/**
	 * Processes an intermediate class inside a specific package (metamodel block).
	 */
	/** §8.4.6: an abstract class — the keyword before 'class', not a class named so (#346). */
	private static boolean isAbstract(QvtOParser.IntermediateClassDefContext ctx) {
		return ctx.children.stream()
				.takeWhile(child -> !"class".equals(child.getText()))
				.anyMatch(child -> "abstract".equals(child.getText()));
	}

		private void processIntermediateClassInPackage(
			QvtOParser.IntermediateClassDefContext ctx, Module module, EPackage targetPkg) {
		String className = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());

		EClass intermediateClass = (EClass) targetPkg.getEClassifier(className);
		if (intermediateClass == null) {
			intermediateClass = EcoreFactory.eINSTANCE.createEClass();
			intermediateClass.setName(className);
			targetPkg.getEClassifiers().add(intermediateClass);
		}
		intermediateClass.setAbstract(isAbstract(ctx));

		if (ctx.typeList() != null) {
			for (QvtOParser.TypeExpressionContext typeCtx : ctx.typeList().typeExpression()) {
				EClassifier resolved = expressionBuilder.resolveTypeExpression(typeCtx);
				if (resolved instanceof EClass superClass) {
					intermediateClass.getESuperTypes().add(superClass);
				}
			}
		}

		for (QvtOParser.ClassifierFeatureContext featureCtx : ctx.classifierFeature()) {
			if (featureCtx.simpleSignature() != null) {
				processClassifierOperation(featureCtx, intermediateClass);
			} else {
				processClassifierFeature(featureCtx, intermediateClass);
			}
		}

		if (module instanceof OperationalTransformation ot) {
			ot.getIntermediateClass().add(intermediateClass);
		} else if ("intermediate".equals(ctx.getChild(0).getText())) {
			moduleIntermediateAnnotation(module).getReferences().add(intermediateClass);
		}
	}

	/**
	 * The annotation a non-transformation module parks its intermediate declarations in,
	 * created on first use.
	 *
	 * @param module the module that declared them
	 * @return the annotation, owned by {@code module}
	 */
	private static EAnnotation moduleIntermediateAnnotation(Module module) {
		EAnnotation annotation = module.getEAnnotation(MODULE_INTERMEDIATE_ANNOTATION);
		if (annotation == null) {
			annotation = EcoreFactory.eINSTANCE.createEAnnotation();
			annotation.setSource(MODULE_INTERMEDIATE_ANNOTATION);
			module.getEAnnotations().add(annotation);
		}
		return annotation;
	}

	/**
	 * Processes an exception inside a specific package (metamodel block).
	 */
	private void processExceptionDefInPackage(
			QvtOParser.ExceptionDefContext ctx, Module module, EPackage targetPkg) {
		String className = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());

		EClass exceptionClass = (EClass) targetPkg.getEClassifier(className);
		if (exceptionClass == null) {
			exceptionClass = EcoreFactory.eINSTANCE.createEClass();
			exceptionClass.setName(className);
			targetPkg.getEClassifiers().add(exceptionClass);
		}

		EAnnotation kindAnn = EcoreFactory.eINSTANCE.createEAnnotation();
		kindAnn.setSource("fennec:intermediate:kind");
		kindAnn.getDetails().put("exception", "true");
		exceptionClass.getEAnnotations().add(kindAnn);

		if (ctx.typeList() != null) {
			for (QvtOParser.TypeExpressionContext typeCtx : ctx.typeList().typeExpression()) {
				EClassifier resolved = expressionBuilder.resolveTypeExpression(typeCtx);
				if (resolved instanceof EClass superClass) {
					exceptionClass.getESuperTypes().add(superClass);
				}
			}
		}
		// §8.3.1.4: Exception is "the base class of all exceptions" — exception E; extends it, and
		// so carries its reason (#340)
		if (exceptionClass.getESuperTypes().isEmpty()
				&& QvtoStandardLibraryTypes.lookup("Exception") instanceof EClass base) {
			exceptionClass.getESuperTypes().add(base);
		}

		for (QvtOParser.ClassifierFeatureContext featureCtx : ctx.classifierFeature()) {
			if (featureCtx.simpleSignature() != null) {
				processClassifierOperation(featureCtx, exceptionClass);
			} else {
				processClassifierFeature(featureCtx, exceptionClass);
			}
		}

		if (module instanceof OperationalTransformation ot) {
			ot.getIntermediateClass().add(exceptionClass);
		}
	}

	/**
	 * Processes a datatype inside a specific package (metamodel block).
	 */
	private void processDatatypeDefInPackage(
			QvtOParser.DatatypeDefContext ctx, Module module, EPackage targetPkg) {
		String className = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());

		EClassifier existing = targetPkg.getEClassifier(className);
		EClass datatypeClass;
		if (existing instanceof EClass ec) {
			datatypeClass = ec;
		} else {
			if (existing != null) {
				targetPkg.getEClassifiers().remove(existing);
			}
			datatypeClass = EcoreFactory.eINSTANCE.createEClass();
			datatypeClass.setName(className);
			targetPkg.getEClassifiers().add(datatypeClass);
		}

		EAnnotation kindAnn = EcoreFactory.eINSTANCE.createEAnnotation();
		kindAnn.setSource("fennec:intermediate:kind");
		kindAnn.getDetails().put("datatype", "true");
		datatypeClass.getEAnnotations().add(kindAnn);

		for (QvtOParser.ClassifierFeatureContext featureCtx : ctx.classifierFeature()) {
			if (featureCtx.simpleSignature() != null) {
				processClassifierOperation(featureCtx, datatypeClass);
			} else {
				processClassifierFeature(featureCtx, datatypeClass);
			}
		}

		if (module instanceof OperationalTransformation ot) {
			ot.getIntermediateClass().add(datatypeClass);
		}
	}

	/**
	 * Processes a primitive inside a specific package (metamodel block).
	 */
	private void processPrimitiveDefInPackage(QvtOParser.PrimitiveDefContext ctx, EPackage targetPkg) {
		String typeName = QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier());

		EClassifier existing = targetPkg.getEClassifier(typeName);
		EDataType primitiveType;
		if (existing instanceof EDataType dt) {
			primitiveType = dt;
		} else {
			if (existing != null) {
				targetPkg.getEClassifiers().remove(existing);
			}
			primitiveType = EcoreFactory.eINSTANCE.createEDataType();
			primitiveType.setName(typeName);
			primitiveType.setInstanceClassName("java.lang.Object");
			targetPkg.getEClassifiers().add(primitiveType);
		}

		EAnnotation kindAnn = EcoreFactory.eINSTANCE.createEAnnotation();
		kindAnn.setSource("fennec:intermediate:kind");
		kindAnn.getDetails().put("primitive", "true");
		primitiveType.getEAnnotations().add(kindAnn);
	}

	/**
	 * §8.4: Processes a single classifier feature (attribute or reference) of an IC.
	 */
	private void processClassifierFeature(QvtOParser.ClassifierFeatureContext featureCtx,
			EClass intermediateClass) {
		String featureName = QvtoExpressionBuilder.qvtoIdentifierText(featureCtx.qvtoIdentifier());

		// Collect modifiers
		boolean isReferences = false;
		boolean isComposes = false;
		@SuppressWarnings("unused")
		boolean isId = false;
		boolean isStatic = false;
		boolean isReadonly = false;
		boolean isDerived = false;
		List<String> stereotypes = new ArrayList<>();

		for (QvtOParser.ClassifierFeatureModifierContext modCtx : featureCtx.classifierFeatureModifier()) {
			if (modCtx.stereotypeQualifier() != null) {
				for (QvtOParser.QvtoIdentifierContext idCtx :
						modCtx.stereotypeQualifier().qvtoIdentifier()) {
					stereotypes.add(QvtoExpressionBuilder.qvtoIdentifierText(idCtx));
				}
			} else {
				String modText = modCtx.getText();
				switch (modText) {
				case "references" -> isReferences = true;
				case "composes" -> isComposes = true;
				case "static" -> isStatic = true;
				case "readonly" -> isReadonly = true;
				case "derived" -> isDerived = true;
				}
			}
		}

		// Determine whether this is an EReference or EAttribute
		EStructuralFeature feature;
		if (isReferences || isComposes) {
			// EReference: type must resolve to an EClass
			EReference ref = EcoreFactory.eINSTANCE.createEReference();
			ref.setName(featureName);
			ref.setContainment(isComposes);

			// Resolve referenced type
			EClassifier resolved = expressionBuilder.resolveTypeExpression(featureCtx.typeExpression());
			if (resolved instanceof EClass targetClass) {
				ref.setEType(targetClass);
			} else {
				ref.setEType(EcorePackage.Literals.EJAVA_OBJECT);
			}

			feature = ref;
		} else {
			EClassifier declared = expressionBuilder.resolveTypeExpression(featureCtx.typeExpression());
			EClassifier elementType = declared instanceof CollectionType collection ? collection.getElementType()
					: declared;
			if (elementType instanceof EClass targetClass) {
				// a class-typed property holds objects: a reference, as an attribute cannot have a
				// class type (Ecore); not contained, as 'composes' was not written
				EReference ref = EcoreFactory.eINSTANCE.createEReference();
				ref.setName(featureName);
				ref.setEType(targetClass);
				feature = ref;
			} else {
				EAttribute attr = EcoreFactory.eINSTANCE.createEAttribute();
				attr.setName(featureName);
				attr.setEType(attributeType(elementType));
				feature = attr;
			}
			if (declared instanceof CollectionType collection && featureCtx.multiplicity() == null) {
				// a collection-typed property is a multi-valued feature of its element type, as a
				// module property is since #339
				feature.setUpperBound(ETypedElement.UNBOUNDED_MULTIPLICITY);
				CollectionKind kind = collection.getKind();
				feature.setOrdered(kind == CollectionKind.SEQUENCE || kind == CollectionKind.ORDERED_SET);
				feature.setUnique(kind == CollectionKind.SET || kind == CollectionKind.ORDERED_SET);
			}
		}

		// Multiplicity
		if (featureCtx.multiplicity() != null) {
			applyMultiplicity(feature, featureCtx.multiplicity());
		}

		// Stereotypes: <<id>> sets EAttribute.isID, others stored as annotations
		for (String stereotype : stereotypes) {
			if ("id".equals(stereotype) && feature instanceof EAttribute attr) {
				attr.setID(true);
				isId = true;
			}
		}
		// Store non-id stereotypes as annotation
		List<String> otherStereotypes = stereotypes.stream()
				.filter(s -> !"id".equals(s) || !(feature instanceof EAttribute))
				.toList();
		if (!otherStereotypes.isEmpty()) {
			EAnnotation ann = EcoreFactory.eINSTANCE.createEAnnotation();
			ann.setSource("fennec:intermediate:stereotype");
			for (String s : otherStereotypes) {
				ann.getDetails().put(s, "true");
			}
			feature.getEAnnotations().add(ann);
		}

		// Modifier annotations (static, readonly, derived)
		if (isStatic) {
			addModifierAnnotation(feature, "static");
		}
		if (isReadonly) {
			addModifierAnnotation(feature, "readonly");
		}
		if (isDerived) {
			feature.setDerived(true);
			addModifierAnnotation(feature, "derived");
		}

		// Opposite property: store as annotation for post-pass resolution
		if (featureCtx.oppositeProperty() != null) {
			QvtOParser.OppositePropertyContext oppCtx = featureCtx.oppositeProperty();
			String oppName = QvtoExpressionBuilder.qvtoIdentifierText(oppCtx.qvtoIdentifier());
			EAnnotation oppAnn = EcoreFactory.eINSTANCE.createEAnnotation();
			oppAnn.setSource("fennec:intermediate:opposite");
			oppAnn.getDetails().put("name", oppName);
			if (oppCtx.multiplicity() != null) {
				oppAnn.getDetails().put("multiplicity",
						oppCtx.multiplicity().multiplicityRange().getText());
			}
			feature.getEAnnotations().add(oppAnn);
		}

		// Default value expression
		if (featureCtx.expression() != null) {
			OclExpression defaultExpr = (OclExpression) expressionBuilder.visit(
					featureCtx.expression());
			if (defaultExpr != null) {
				EAnnotation ann = EcoreFactory.eINSTANCE.createEAnnotation();
				ann.setSource("fennec:intermediate:default");
				ann.getReferences().add(defaultExpr);
				feature.getEAnnotations().add(ann);
			}
		}

		intermediateClass.getEStructuralFeatures().add(feature);
	}

	/**
	 * The Ecore type an intermediate attribute of the declared type has (§8.1.10, #404): the one
	 * whose instance class is what the engine computes with — Integer unbounded (#322), Real a
	 * BigDecimal, Boolean null by default (#339) — so a written value fits and reads back as the
	 * same OCL value. A data type of a metamodel or of the module stays itself; what has no Ecore
	 * counterpart (UnlimitedNatural, tuples, Dict, OclAny, an unknown type) stays EJavaObject,
	 * which the type rules read as unknown.
	 */
	private static EClassifier attributeType(EClassifier declared) {
		if (declared instanceof PrimitiveType primitive) {
			return switch (primitive.getName()) {
				case "String" -> EcorePackage.Literals.ESTRING;
				case "Boolean" -> EcorePackage.Literals.EBOOLEAN_OBJECT;
				case "Integer" -> EcorePackage.Literals.EBIG_INTEGER;
				case "Real" -> EcorePackage.Literals.EBIG_DECIMAL;
				default -> EcorePackage.Literals.EJAVA_OBJECT;
			};
		}
		if (declared instanceof EDataType && !(declared instanceof OclType)) {
			return declared;
		}
		return EcorePackage.Literals.EJAVA_OBJECT;
	}

	/**
	 * §8.4: Processes a classifier_operation (method declaration) inside an intermediate class.
	 * Creates an EOperation on the EClass. Declaration only — no body execution (like Eclipse).
	 */
	private void processClassifierOperation(QvtOParser.ClassifierFeatureContext featureCtx,
			EClass intermediateClass) {
		String opName = QvtoExpressionBuilder.qvtoIdentifierText(featureCtx.qvtoIdentifier());

		EOperation op = EcoreFactory.eINSTANCE.createEOperation();
		op.setName(opName);

		// Return type
		EClassifier returnType = expressionBuilder.resolveTypeExpression(featureCtx.typeExpression());
		if (returnType != null && !(returnType instanceof OclType)) {
			op.setEType(returnType);
		} else if (returnType instanceof PrimitiveType pt) {
			EDataType dt = EcoreFactory.eINSTANCE.createEDataType();
			dt.setName(pt.getName());
			op.setEType(dt);
		}

		// Parameters from simpleSignature
		if (featureCtx.simpleSignature().paramList() != null) {
			for (QvtOParser.ParamContext paramCtx :
					featureCtx.simpleSignature().paramList().param()) {
				EParameter eParam =
						EcoreFactory.eINSTANCE.createEParameter();
				eParam.setName(paramName(paramCtx, op.getEParameters().size()));

				EClassifier paramType = expressionBuilder.resolveTypeExpression(
						paramCtx.typeSpec().typeExpression());
				if (paramType != null && !(paramType instanceof OclType)) {
					eParam.setEType(paramType);
				} else if (paramType instanceof PrimitiveType pt) {
					EDataType dt = EcoreFactory.eINSTANCE.createEDataType();
					dt.setName(pt.getName());
					eParam.setEType(dt);
				}
				op.getEParameters().add(eParam);
			}
		}

		intermediateClass.getEOperations().add(op);
	}

	/**
	 * §8.4: Applies multiplicity bounds from grammar context to a structural feature.
	 */
	private void applyMultiplicity(EStructuralFeature feature,
			QvtOParser.MultiplicityContext multCtx) {
		QvtOParser.MultiplicityRangeContext range = multCtx.multiplicityRange();
		String text = range.getText();

		if ("*".equals(text)) {
			feature.setLowerBound(0);
			feature.setUpperBound(-1);
		} else if (text.contains("..")) {
			// e.g. "0..1", "1..*", "0..*"
			String[] parts = text.split("\\.\\.");
			feature.setLowerBound(Integer.parseInt(parts[0]));
			feature.setUpperBound("*".equals(parts[1]) ? -1 : Integer.parseInt(parts[1]));
		} else {
			// Single integer, e.g. "1", "3"
			int val = Integer.parseInt(text);
			feature.setLowerBound(val);
			feature.setUpperBound(val);
		}
	}

	private void addModifierAnnotation(EStructuralFeature feature, String modifier) {
		EAnnotation ann = feature.getEAnnotation("fennec:intermediate:modifier");
		if (ann == null) {
			ann = EcoreFactory.eINSTANCE.createEAnnotation();
			ann.setSource("fennec:intermediate:modifier");
			feature.getEAnnotations().add(ann);
		}
		ann.getDetails().put(modifier, "true");
	}

	/**
	 * §8.4: Post-pass — resolves opposite properties across all intermediate classes.
	 * For each feature with a "fennec:intermediate:opposite" annotation, creates the
	 * implicit opposite EReference on the target class and links both directions.
	 */
	private void resolveOppositeProperties(Module module) {
		if (!(module instanceof OperationalTransformation ot)) {
			return;
		}
		for (EClass ic : ot.getIntermediateClass()) {
			for (EStructuralFeature sf : new ArrayList<>(ic.getEStructuralFeatures())) {
				EAnnotation oppAnn = sf.getEAnnotation("fennec:intermediate:opposite");
				if (oppAnn == null || !(sf instanceof EReference ref)) {
					continue;
				}
				String oppName = oppAnn.getDetails().get("name");
				String oppMult = oppAnn.getDetails().get("multiplicity");

				// Target class is the EReference's type
				if (!(ref.getEType() instanceof EClass targetClass)) {
					continue;
				}

				// Check if the opposite already exists on the target class
				EStructuralFeature existingOpp = targetClass.getEStructuralFeature(oppName);
				if (existingOpp instanceof EReference existingRef) {
					ref.setEOpposite(existingRef);
					existingRef.setEOpposite(ref);
				} else if (existingOpp == null) {
					// Create implicit opposite reference on the target class
					EReference implicitOpp = EcoreFactory.eINSTANCE.createEReference();
					implicitOpp.setName(oppName);
					implicitOpp.setEType(ic);
					// Apply opposite multiplicity if specified
					if (oppMult != null) {
						if ("*".equals(oppMult)) {
							implicitOpp.setLowerBound(0);
							implicitOpp.setUpperBound(-1);
						} else if (oppMult.contains("..")) {
							String[] parts = oppMult.split("\\.\\.");
							implicitOpp.setLowerBound(Integer.parseInt(parts[0]));
							implicitOpp.setUpperBound(
									"*".equals(parts[1]) ? -1 : Integer.parseInt(parts[1]));
						} else {
							int val = Integer.parseInt(oppMult);
							implicitOpp.setLowerBound(val);
							implicitOpp.setUpperBound(val);
						}
					}
					targetClass.getEStructuralFeatures().add(implicitOpp);
					ref.setEOpposite(implicitOpp);
					implicitOpp.setEOpposite(ref);
				}
			}
		}
	}

	/**
	 * §8.2.1.3: Gets or creates the implicit _INTERMEDIATE package for intermediate classes.
	 * Registers the package in the packageRegistry so type resolution works.
	 */
	private EPackage getOrCreateIntermediatePackage(Module module) {
		if (intermediatePackage != null) {
			return intermediatePackage;
		}
		// A deterministic nsURI: the same source parses to the same package, which is what a
		// reproducible unit fingerprint needs (#138). It used to carry a per-parse counter to
		// avoid collisions in the global registry — but the package is no longer registered
		// there: the unit's own intermediate classes resolve through declaredPackages (#158).
		intermediatePackageUri = INTERMEDIATE_NS_PREFIX + module.getName();
		EPackage pkg = EcoreFactory.eINSTANCE.createEPackage();
		pkg.setName("_INTERMEDIATE");
		pkg.setNsPrefix("_intermediate");
		pkg.setNsURI(intermediatePackageUri);
		intermediatePackage = pkg;
		// The unit's own namespace: its intermediate classes resolve like any declared package
		// (QVT v1.3 §8.1.10), not through a scan of the registry (#158)
		declaredPackages.add(pkg);
		// Register as sub-package of the module for discoverability
		module.getESubpackages().add(pkg);
		return pkg;
	}

	// ==================== Tag ====================

	private EAnnotation buildTag(QvtOParser.TagDeclContext ctx) {
		EAnnotation annotation = EcoreFactory.eINSTANCE.createEAnnotation();
		String tagSource = ctx.STRING_LITERAL() != null
				? ctx.STRING_LITERAL().getText()
				: ctx.DOUBLE_QUOTED_STRING().getText();
		annotation.setSource(tagSource.substring(1, tagSource.length() - 1));

		// Store the tag target path (e.g. "ecore::EPackage::name")
		if (ctx.tagTarget() != null) {
			String targetPath = ctx.tagTarget().qvtoIdentifier().stream()
					.map(QvtoExpressionBuilder::qvtoIdentifierText)
					.reduce((a, b) -> a + "::" + b)
					.orElse("");
			annotation.getDetails().put("target", targetPath);
		}

		if (ctx.expression() != null) {
			OclExpression value = (OclExpression) expressionBuilder.visit(ctx.expression());
			// Store tag value — extract string from StringLiteralExp
			if (value instanceof StringLiteralExp strLit) {
				annotation.getDetails().put("value", strLit.getStringSymbol());
			} else {
				annotation.getDetails().put("value", value.toString());
			}
		}

		return annotation;
	}

	// ==================== Typedef ====================

	@Override
	public Typedef visitTypedefDecl(QvtOParser.TypedefDeclContext ctx) {
		Typedef typedef = IMP.createTypedef();
		typedef.setName(QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier()));

		EClassifier baseType = expressionBuilder.resolveTypeExpression(ctx.typeExpression());
		if (baseType != null && !(baseType instanceof OclType)) {
			typedef.setBase(baseType);
		}
		// A reference to the typedef name resolves to the type it stands for
		localTypes.put(typedef.getName(), baseClassifier(baseType));
		localTypes.values().removeIf(Objects::isNull);

		if (ctx.expression() != null) {
			typedef.setCondition((OclExpression) expressionBuilder.visit(ctx.expression()));
		}

		return typedef;
	}

	// ==================== Helpers ====================

	private ModelParameter buildModelParameter(QvtOParser.ModelParamContext ctx) {
		ModelParameter param = QVTO.createModelParameter();
		// §8.2.1.15: "The default direction kind is in" — library L(SRC) (§8.1.4, #346)
		param.setKind(ctx.directionKind() != null ? resolveDirection(ctx.directionKind().getText()) : DirectionKind.IN);

		// §8.1.1, §8.2.1.5: Check if typeSpec wraps a CollectionType around a ModelType
		// e.g. 'in many : Sequence(SRC)' → collectionKind=SEQUENCE, inner type name='SRC'
		String modelTypeName;
		if (ctx.typeSpec() != null && ctx.typeSpec().typeExpression() != null
				&& ctx.typeSpec().typeExpression().collectionType() != null) {
			var collType = ctx.typeSpec().typeExpression().collectionType();
			param.setCollectionKind(
					QvtoExpressionBuilder.resolveCollectionKind(collType.collectionKind().getText()));
			modelTypeName = collType.typeExpression().getText();
		} else if (ctx.typeSpec() != null && ctx.typeSpec().typeExpression() != null) {
			modelTypeName = ctx.typeSpec().typeExpression().getText();
		} else {
			modelTypeName = null;
		}

		// §8.4: Named param (directionKind name ':' typeSpec) vs unnamed (directionKind typeSpec)
		if (ctx.qvtoIdentifier() != null) {
			param.setName(QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier()));
		} else {
			// Unnamed: derive name from inner type (e.g., 'out Sequence(ecore)' → name 'ecore')
			param.setName(modelTypeName != null ? modelTypeName : "unnamed");
		}

		// Store the type name from typeSpec for later linking to ModelType
		if (modelTypeName != null) {
			EAnnotation ann = EcoreFactory.eINSTANCE.createEAnnotation();
			ann.setSource("qvto.modeltype");
			ann.getDetails().put("name", modelTypeName);
			param.getEAnnotations().add(ann);
		}
		return param;
	}

	private void buildSignature(
			ImperativeOperation operation,
			QvtOParser.MappingSignatureContext sigCtx) {
		// Input parameters (labeled 'inputParams' in grammar)
		if (sigCtx.inputParams != null) {
			for (QvtOParser.ParamContext paramCtx : sigCtx.inputParams.param()) {
				MappingParameter param = QVTO.createMappingParameter();
				param.setName(paramName(paramCtx, operation.getEParameters().size()));
				setDefaultValue(param, paramCtx);
				// §8.2.1.12: the direction decides what the caller sees afterwards (#336)
				if (paramCtx.directionKind() != null) {
					param.setKind(resolveDirection(paramCtx.directionKind().getText()));
				}
				EClassifier type = expressionBuilder.resolveTypeExpression(paramCtx.typeSpec().typeExpression());
				if (type != null) {
					setParameterType(param, type);
				}
				recordExtentLocation(param, paramCtx.typeSpec());
				operation.getEParameters().add(param);
			}
		}

		// Result parameters (§8.4: named 'r : Type' or unnamed 'Type' → implicit 'result').
		// A mapping's results are mapping parameters (§8.2.1.16), out, and may name the extent
		// their object is created in.
		if (sigCtx.resultList() != null) {
			for (QvtOParser.ResultParamContext rCtx : sigCtx.resultList().resultParam()) {
				MappingParameter resultParam = QVTO.createMappingParameter();
				resultParam.setKind(DirectionKind.OUT);
				QvtOParser.TypeSpecContext typeSpec;
				if (rCtx instanceof QvtOParser.NamedResultContext named) {
					resultParam.setName(QvtoExpressionBuilder.qvtoIdentifierText(
							named.qvtoIdentifier()));
					typeSpec = named.typeSpec();
				} else {
					resultParam.setName("result");
					typeSpec = ((QvtOParser.UnnamedResultContext) rCtx).typeSpec();
				}
				EClassifier type = expressionBuilder.resolveTypeExpression(typeSpec.typeExpression());
				if (type != null) {
					setParameterType(resultParam, type);
				}
				recordExtentLocation(resultParam, typeSpec);
				operation.getResult().add(resultParam);
			}
		}
	}

	/** §8.2.1.16: remembers {@code T@extent} to be resolved against the model parameters. */
	private void recordExtentLocation(MappingParameter param, QvtOParser.TypeSpecContext typeSpec) {
		if (typeSpec.qvtoIdentifier() != null) {
			pendingExtentLocations.add(new PendingExtentLocation(param, typeSpec.qvtoIdentifier().getStart()));
		}
	}

	/**
	 * §8.2.1.16: resolves each {@code @extent} of a mapping parameter to the model parameter of
	 * that name. A name that is none of them is an error, as an unknown type is.
	 */
	private void resolvePendingExtentLocations(Module module) {
		for (PendingExtentLocation pending : pendingExtentLocations) {
			String name = pending.extent().getText();
			ModelParameter extent = null;
			if (module instanceof OperationalTransformation transformation) {
				for (ModelParameter mp : transformation.getModelParameter()) {
					if (name.equals(mp.getName())) {
						extent = mp;
						break;
					}
				}
			}
			if (extent != null) {
				pending.parameter().setExtent(extent);
			} else {
				diagnostics.add(new ParseDiagnostic("Unknown extent '" + name
						+ "': not a model parameter of the transformation",
						pending.extent().getLine(), pending.extent().getCharPositionInLine()));
			}
		}
		pendingExtentLocations.clear();
	}

	private void buildSimpleSignature(
			ImperativeOperation operation,
			QvtOParser.SimpleSignatureContext sigCtx) {
		if (sigCtx == null || sigCtx.paramList() == null) {
			return;
		}
		for (QvtOParser.ParamContext paramCtx : sigCtx.paramList().param()) {
			VarParameter param = QVTO.createVarParameter();
			param.setName(paramName(paramCtx, operation.getEParameters().size()));
			setDefaultValue(param, paramCtx);
			if (paramCtx.directionKind() != null) {
				param.setKind(resolveDirection(paramCtx.directionKind().getText()));
			}
			EClassifier type = expressionBuilder.resolveTypeExpression(paramCtx.typeSpec().typeExpression());
			if (type != null) {
				setParameterType(param, type);
			}
			operation.getEParameters().add(param);
		}
	}

	private void setupOperationEnvironment(
			ImperativeOperation operation) {
		// self (context parameter) — set type so self.property resolves during parsing
		if (operation.getContext() != null) {
			Variable selfVar = OCL.createVariable();
			selfVar.setName("self");
			EClassifier ctxType = operation.getContext().getEType();
			if (ctxType != null) {
				selfVar.setType(ctxType);
			}
			this.environment = this.environment.nested(selfVar);
		}

		// Parameters — set type for property resolution
		for (var param : operation.getEParameters()) {
			Variable paramVar = OCL.createVariable();
			paramVar.setName(param.getName());
			if (param.getEType() != null) {
				paramVar.setType(param.getEType());
			}
			this.environment = this.environment.nested(paramVar);
		}

		// Result variables — set type for property resolution
		for (var resultParam : operation.getResult()) {
			Variable resultVar = OCL.createVariable();
			resultVar.setName(resultParam.getName());
			if (resultParam.getEType() != null) {
				resultVar.setType(resultParam.getEType());
			}
			this.environment = this.environment.nested(resultVar);
		}

		// §8.1.18: the implicit 'result' is the single result's type, or a tuple of the named
		// results when there are several, which is how the evaluator binds it (#336). The parse
		// has to agree: result.a is a tuple part, not a feature of the first result's type, and
		// QvtoParserSupport#unknownProperties would otherwise reject it (#430).
		Variable resultVar = OCL.createVariable();
		resultVar.setName("result");
		if (operation instanceof Constructor && operation.getResult().isEmpty()) {
			// §8.2.1.13: a constructor declares no result; what it constructs is of its context
			// type, and the evaluator binds that to 'result' (#497)
			if (operation.getContext() != null && operation.getContext().getEType() != null) {
				resultVar.setType(operation.getContext().getEType());
			}
		} else if (operation.getResult().size() == 1) {
			if (operation.getResult().get(0).getEType() != null) {
				resultVar.setType(operation.getResult().get(0).getEType());
			}
		} else if (operation.getResult().size() > 1) {
			var tuple = OCL.createTupleType();
			for (var resultParam : operation.getResult()) {
				var part = OCL.createTuplePart();
				part.setName(resultParam.getName());
				part.setType(resultParam.getEType());
				tuple.getOwnedParts().add(part);
			}
			resultVar.setType(tuple);
		}
		this.environment = this.environment.nested(resultVar);

		updateExpressionBuilder();
	}

	private void setOperationNameAndContext(
			ImperativeOperation operation,
			QvtOParser.ScopedNameContext scopedNameCtx) {
		String fullName = expressionBuilder.scopedNameText(scopedNameCtx);
		int colonIdx = fullName.lastIndexOf("::");
		if (colonIdx >= 0) {
			String opName = fullName.substring(colonIdx + 2);
			operation.setName(opName);

			VarParameter ctxParam = QVTO.createVarParameter();
			ctxParam.setName("self");
			// §8.2.1.10: Resolve context type so engine can dispatch by owner type
			EClassifier contextType = expressionBuilder.resolveContextType(scopedNameCtx);
			if (contextType != null) {
				setParameterType(ctxParam, contextType);
			}
			operation.setContext(ctxParam);
		} else {
			operation.setName(fullName);
		}
	}

	private void setParameterType(VarParameter param, EClassifier type) {
		if (type != null && !(type instanceof OclType)) {
			param.setEType(type);
		} else if (type instanceof PrimitiveType pt) {
			// §8.2.1.10: Store primitive context type as EDataType for engine dispatch
			EDataType dt = EcoreFactory.eINSTANCE.createEDataType();
			dt.setName(pt.getName());
			param.setEType(dt);
		}
	}

	private void setFeatureType(ContextualProperty prop, EClassifier type) {
		if (type instanceof CollectionType collectionType) {
			// A collection-typed property is a multi-valued feature of its element type: an
			// assignment flattens into it and drops nulls (§8.2.2.11). Before #339 it was left
			// untyped and single-valued.
			prop.setUpperBound(ETypedElement.UNBOUNDED_MULTIPLICITY);
			CollectionKind kind = collectionType.getKind();
			prop.setOrdered(kind == CollectionKind.SEQUENCE || kind == CollectionKind.ORDERED_SET);
			prop.setUnique(kind == CollectionKind.SET || kind == CollectionKind.ORDERED_SET);
			setFeatureType(prop, collectionType.getElementType());
		} else if (type != null && !(type instanceof OclType)) {
			prop.setEType(type);
		}
	}

	private void processModuleUsage(Module module, QvtOParser.ModuleUsageContext ctx) {
		String kind = ctx.moduleUsageKind().getText();
		for (QvtOParser.ModuleRefContext refCtx : ctx.moduleRefList().moduleRef()) {
			ModuleImport imp = QVTO.createModuleImport();
			imp.setKind("extends".equals(kind) ? ImportKind.EXTENSION : ImportKind.ACCESS);
			recordImportPosition(imp, refCtx);
			// Store qualified name as stub for link-time resolution
			String qualifiedName = moduleRefNameText(refCtx.moduleRefName());
			// Create OperationalTransformation stub so TransformationInstantiationExp
			// can reference it (Library would fail the instanceof check in visitNewExp)
			OperationalTransformation stub = QVTO.createOperationalTransformation();
			stub.setName(qualifiedName);
			markAsLinkerStub(stub);
			imp.setImportedModule(stub);
			module.getModuleImport().add(imp);
			// Track for TransformationInstantiationExp detection in visitNewExp
			importedModuleStubs.put(qualifiedName, stub);
			// Also track simple name (last segment) for unqualified references
			int colonIdx = qualifiedName.lastIndexOf("::");
			if (colonIdx >= 0) {
				importedModuleStubs.put(qualifiedName.substring(colonIdx + 2), stub);
			}
		}
	}

	/**
	 * §8.4.7: Standalone access declaration — unit-level or module-level.
	 */
	private void processAccessDecl(QvtOParser.AccessDeclContext ctx, Module module) {
		for (QvtOParser.ModuleRefContext refCtx : ctx.moduleRefList().moduleRef()) {
			ModuleImport imp = QVTO.createModuleImport();
			imp.setKind(ImportKind.ACCESS);
			recordImportPosition(imp, refCtx);
			String qualifiedName = moduleRefNameText(refCtx.moduleRefName());
			OperationalTransformation stub = QVTO.createOperationalTransformation();
			stub.setName(qualifiedName);
			markAsLinkerStub(stub);
			imp.setImportedModule(stub);
			module.getModuleImport().add(imp);
			importedModuleStubs.put(qualifiedName, stub);
			int colonIdx = qualifiedName.lastIndexOf("::");
			if (colonIdx >= 0) {
				importedModuleStubs.put(qualifiedName.substring(colonIdx + 2), stub);
			}
		}
	}

	private void applyQualifier(OperationalTransformation transformation, String qualifier) {
		if ("blackbox".equals(qualifier)) {
			transformation.setIsBlackbox(true);
		} else if ("abstract".equals(qualifier)) {
			// The metamodel has no feature for it; kept for the well-formedness check of §8.2.1.1
			// ("No entry operation should be defined") (#347)
			EcoreUtil.setAnnotation(transformation, QvtoParserSupport.QUALIFIER_ANNOTATION, "abstract", "true");
		}
	}

	private void applyOperationQualifier(
			ImperativeOperation operation,
			String qualifier) {
		if ("blackbox".equals(qualifier)) {
			operation.setIsBlackbox(true);
		}
	}

	/**
	 * Where each expression node stood, for runtime diagnostics (#116), and where each import
	 * declaration stood, for link diagnostics (#264).
	 *
	 * @return the positions, by node identity
	 */
	Map<EObject, SourcePosition> getNodePositions() {
		Map<EObject, SourcePosition> positions = new IdentityHashMap<>(importPositions);
		positions.putAll(earlierPositions);
		if (expressionBuilder != null) {
			positions.putAll(expressionBuilder.getNodePositions());
		}
		return positions;
	}

	private void recordImportPosition(ModuleImport imp, ParserRuleContext ctx) {
		if (ctx.getStart() != null) {
			importPositions.put(imp, new SourcePosition(ctx.getStart().getLine(),
					ctx.getStart().getCharPositionInLine()));
		}
	}

	/**
	 * Returns the diagnostics collected while building — unresolved metamodels (#66).
	 */
	List<Resource.Diagnostic> getDiagnostics() {
		return diagnostics;
	}

	/** @return what the parse wants to say without rejecting the unit (#430) */
	List<Resource.Diagnostic> getWarnings() {
		return warnings;
	}

	/** @return the properties that resolved nowhere while the expressions were built (#430) */
	List<QvtoExpressionBuilder.UnresolvedType> getUnresolvedTypes() {
		return unresolvedTypes;
	}

	List<QvtoExpressionBuilder.UnknownProperty> getUnknownProperties() {
		return unknownProperties;
	}

	private EPackage resolvePackageRef(QvtOParser.PackageRefContext ctx) {
		// §8.4 <uri> ::= <STRING>, in either quote style (#337)
		String uri = ctx.uri() != null ? ctx.uri().getText().substring(1, ctx.uri().getText().length() - 1) : null;
		if (ctx.pathName() != null) {
			String name = String.join("::", QvtoExpressionBuilder.nameSegments(ctx.pathName()));

			// Try the nsURI in parens
			if (uri != null) {
				if (packageRegistry != null) {
					EPackage pkg = packageRegistry.getEPackage(uri);
					if (pkg != null) {
						return pkg;
					}
				}
			}

			// Try by name
			if (packageRegistry != null) {
				for (Object key : packageRegistry.keySet().toArray()) {
					EPackage pkg = packageRegistry.getEPackage((String) key);
					if (pkg != null && name.equals(pkg.getName())) {
						return pkg;
					}
				}
			}
		} else if (uri != null && packageRegistry != null) {
			return packageRegistry.getEPackage(uri);
		}
		return null;
	}

	/**
	 * Gets or creates the internal EClass that holds module operations.
	 * Since Module extends EPackage (not EClass), operations are stored
	 * on an EClass named after the module within the package.
	 */
	private void resolvePendingExtensions(Module module) {
		if (pendingExtensions.isEmpty()) {
			return;
		}
		EClass moduleClass = getOrCreateModuleClass(module);
		for (PendingExtension pe : pendingExtensions) {
			// Extract simple name from scoped name (e.g., "SourceElement::toHigh" → "toHigh")
			String simpleName = pe.name.contains("::")
					? pe.name.substring(pe.name.lastIndexOf("::") + 2)
					: pe.name;
			for (EOperation op : moduleClass.getEOperations()) {
				if (op instanceof MappingOperation mo && simpleName.equals(mo.getName())) {
					switch (pe.kind) {
					case "inherits" -> pe.mapping.getInherited().add(mo);
					case "merges" -> pe.mapping.getMerged().add(mo);
					case "disjuncts" -> pe.mapping.getDisjunct().add(mo);
					default -> { /* ignore unknown kinds */ }
					}
					break;
				}
			}
		}
		pendingExtensions.clear();
	}

	private EClass getOrCreateModuleClass(Module module) {
		String className = module.getName() != null ? module.getName() : "_Module";
		for (EClassifier classifier : module.getEClassifiers()) {
			if (classifier instanceof EClass ec && className.equals(ec.getName())) {
				return ec;
			}
		}
		EClass moduleClass = EcoreFactory.eINSTANCE.createEClass();
		moduleClass.setName(className);
		module.getEClassifiers().add(moduleClass);
		return moduleClass;
	}

	/**
	 * A parameter's name, or for an unnamed one — constructor Column::Column(String, String)
	 * (§8.1.8) — a synthetic name by its position, which no script can write (#346).
	 */
	private static String paramName(QvtOParser.ParamContext ctx, int index) {
		return ctx.qvtoIdentifier() != null ? QvtoExpressionBuilder.qvtoIdentifierText(ctx.qvtoIdentifier())
				: "_param" + (index + 1);
	}

	/** §8.4 <init_part>: the value an omitted argument takes (#346). */
	private void setDefaultValue(VarParameter param, QvtOParser.ParamContext ctx) {
		if (ctx.defaultValue != null) {
			param.setOwnedInit((OclExpression) expressionBuilder.visit(ctx.defaultValue));
		}
	}

	private DirectionKind resolveDirection(String text) {
		return switch (text) {
			case "out" -> DirectionKind.OUT;
			case "inout" -> DirectionKind.INOUT;
			default -> DirectionKind.IN;
		};
	}

	/**
	 * Registers every {@code typedef} of the module before its elements are visited, so
	 * that a reference to the declared name resolves regardless of declaration order —
	 * the same reason intermediate class shells are pre-created.
	 *
	 * <p>A typedef over a primitive maps to the corresponding Ecore data type: OCL's
	 * {@code String} is Ecore's {@code EString}, and a variable declared with the alias
	 * has to end up with a usable type either way.
	 */
	/**
	 * Collects the signatures of the helpers and queries before any body is built, so that a call
	 * of one — also one further down — has the declared result type and its arguments are checked
	 * against the parameters (§8.2.1.12, #345, #378). The types are resolved again when the
	 * operation is built; what that reports is reported there, once.
	 */
	private void collectOperationSignatures(List<QvtOParser.ModuleElementContext> elements) {
		updateExpressionBuilder();
		int reported = diagnostics.size();
		for (QvtOParser.ModuleElementContext element : elements) {
			QvtOParser.ScopedNameContext name;
			QvtOParser.SimpleSignatureContext signature;
			QvtOParser.ResultListContext results;
			if (element.helperDef() != null) {
				name = element.helperDef().scopedName();
				signature = element.helperDef().simpleSignature();
				results = element.helperDef().resultList();
			} else if (element.queryDef() != null) {
				name = element.queryDef().scopedName();
				signature = element.queryDef().simpleSignature();
				results = element.queryDef().resultList();
			} else {
				if (element.mappingDef() != null) {
					collectMappingResult(element.mappingDef());
				}
				continue;
			}
			String fullName = expressionBuilder.scopedNameText(name);
			int colon = fullName.lastIndexOf("::");
			EClassifier owner = colon >= 0 ? expressionBuilder.resolveContextType(name) : null;
			if (colon >= 0 && owner == null) {
				continue; // a context that does not resolve: nothing to check calls against
			}
			List<String> parameterNames = new ArrayList<>();
			List<EClassifier> parameterTypes = new ArrayList<>();
			int required = 0;
			if (signature != null && signature.paramList() != null) {
				for (QvtOParser.ParamContext param : signature.paramList().param()) {
					parameterNames.add(paramName(param, parameterNames.size()));
					parameterTypes.add(expressionBuilder.resolveTypeExpression(param.typeSpec().typeExpression()));
					if (param.defaultValue == null) {
						required = parameterNames.size();
					}
				}
			}
			EClassifier type = null;
			if (results != null && results.resultParam().size() == 1) {
				QvtOParser.ResultParamContext result = results.resultParam().get(0);
				QvtOParser.TypeSpecContext typeSpec = result instanceof QvtOParser.NamedResultContext named
						? named.typeSpec() : ((QvtOParser.UnnamedResultContext) result).typeSpec();
				type = expressionBuilder.resolveTypeExpression(typeSpec.typeExpression());
			}
			definitions.add(new AbstractExpressionBuilder.Definition(owner,
					colon >= 0 ? fullName.substring(colon + 2) : fullName, parameterNames, parameterTypes, required, type));
		}
		// reported again where each operation is built
		diagnostics.subList(reported, diagnostics.size()).clear();
		updateExpressionBuilder();
	}

	/** The result type a mapping declares, for typing a call of it (§8.2.1.16, #378). */
	private void collectMappingResult(QvtOParser.MappingDefContext mapping) {
		String fullName = expressionBuilder.scopedNameText(mapping.scopedName());
		int colon = fullName.lastIndexOf("::");
		String name = colon >= 0 ? fullName.substring(colon + 2) : fullName;
		QvtOParser.ResultListContext results = mapping.mappingSignature().resultList();
		EClassifier type = null;
		if (results != null && results.resultParam().size() == 1) {
			QvtOParser.ResultParamContext result = results.resultParam().get(0);
			QvtOParser.TypeSpecContext typeSpec = result instanceof QvtOParser.NamedResultContext named
					? named.typeSpec() : ((QvtOParser.UnnamedResultContext) result).typeSpec();
			type = expressionBuilder.resolveTypeExpression(typeSpec.typeExpression());
		}
		mappingResults.computeIfAbsent(name, k -> new ArrayList<>()).add(type);
	}

	private void preRegisterTypedefs(List<QvtOParser.ModuleElementContext> elements) {
		for (QvtOParser.ModuleElementContext elemCtx : elements) {
			if (elemCtx.typedefDecl() == null) {
				continue;
			}
			String name = QvtoExpressionBuilder.qvtoIdentifierText(
					elemCtx.typedefDecl().qvtoIdentifier());
			EClassifier baseType = expressionBuilder.resolveTypeExpression(
					elemCtx.typedefDecl().typeExpression());
			EClassifier resolved = baseClassifier(baseType);
			if (name != null && resolved != null) {
				localTypes.put(name, resolved);
			}
		}
	}

	/**
	 * The Ecore type a configuration property declared, or {@code null} if a configuration
	 * cannot carry it. Eclipse QVTo draws the same line — QvtOperationalUtil#
	 * isCreateFromStringSupported is "a primitive type or an EDataType" — so a metamodel class,
	 * a collection, a tuple and a dictionary are out, and an enumeration is in (#503).
	 */
	private static EClassifier configPropertyType(EClassifier declaredType) {
		EClassifier base = baseClassifier(declaredType);
		return base instanceof EDataType ? base : null;
	}

	/** The type as the script wrote it, for a diagnostic about it. */
	private static String typeExpressionText(QvtOParser.TypeExpressionContext ctx) {
		return ctx == null ? "?" : ctx.getText();
	}

	/**
	 * Returns the Ecore classifier a typedef base type stands for, or {@code null}.
	 */
	private static EClassifier baseClassifier(EClassifier baseType) {
		if (baseType != null && !(baseType instanceof OclType)) {
			return baseType;
		}
		if (baseType instanceof PrimitiveType pt) {
			return switch (pt.getName()) {
				case "String" -> EcorePackage.Literals.ESTRING;
				case "Integer" -> EcorePackage.Literals.EINT;
				case "Real" -> EcorePackage.Literals.EDOUBLE;
				case "Boolean" -> EcorePackage.Literals.EBOOLEAN;
				default -> null;
			};
		}
		return null;
	}

	private void updateExpressionBuilder() {
		// Every operation gets a builder of its own; what the previous one recorded is kept — only
		// the last builder's positions reached the engine, so a run-time diagnostic of every
		// operation but the last had no position (#116)
		if (this.expressionBuilder != null) {
			earlierPositions.putAll(this.expressionBuilder.getNodePositions());
		}
		this.expressionBuilder = new QvtoExpressionBuilder(this.environment, this.packageRegistry, scope);
	}

	private String qualifiedNameText(QvtOParser.QualifiedNameContext ctx) {
		return expressionBuilder.qualifiedNameText(ctx);
	}

	/**
	 * Extracts the text from a moduleRefName rule, normalizing separators to '::' (spec-conform).
	 * The grammar accepts both '::' and '.' as separators for Eclipse compatibility.
	 */
	private static String moduleRefNameText(QvtOParser.ModuleRefNameContext ctx) {
		var ids = ctx.qvtoIdentifier();
		if (ids.size() == 1) {
			return ids.get(0).getText();
		}
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < ids.size(); i++) {
			if (i > 0) {
				sb.append("::");
			}
			sb.append(ids.get(i).getText());
		}
		return sb.toString();
	}

	private static void markAsLinkerStub(Module module) {
		EAnnotation ann = EcoreFactory.eINSTANCE.createEAnnotation();
		ann.setSource(LINKER_STUB_ANNOTATION);
		module.getEAnnotations().add(ann);
	}
}
