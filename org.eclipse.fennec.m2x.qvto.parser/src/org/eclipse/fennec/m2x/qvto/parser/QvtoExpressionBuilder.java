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
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.eclipse.emf.ecore.EAnnotation;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EEnum;
import org.eclipse.emf.ecore.EEnumLiteral;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.fennec.m2x.model.imperativeocl.AltExp;
import org.eclipse.fennec.m2x.model.imperativeocl.AssertExp;
import org.eclipse.fennec.m2x.model.imperativeocl.AssignExp;
import org.eclipse.fennec.m2x.model.imperativeocl.BlockExp;
import org.eclipse.fennec.m2x.model.imperativeocl.BreakExp;
import org.eclipse.fennec.m2x.model.imperativeocl.CatchExp;
import org.eclipse.fennec.m2x.model.imperativeocl.ComputeExp;
import org.eclipse.fennec.m2x.model.imperativeocl.ContinueExp;
import org.eclipse.fennec.m2x.model.imperativeocl.ForExp;
import org.eclipse.fennec.m2x.model.imperativeocl.ImperativeIterateExp;
import org.eclipse.fennec.m2x.model.imperativeocl.ImperativeOclFactory;
import org.eclipse.fennec.m2x.model.imperativeocl.InstantiationExp;
import org.eclipse.fennec.m2x.model.imperativeocl.LogExp;
import org.eclipse.fennec.m2x.model.imperativeocl.RaiseExp;
import org.eclipse.fennec.m2x.model.imperativeocl.ReturnExp;
import org.eclipse.fennec.m2x.model.imperativeocl.SeverityKind;
import org.eclipse.fennec.m2x.model.imperativeocl.SwitchExp;
import org.eclipse.fennec.m2x.model.imperativeocl.TransformationInstantiationExp;
import org.eclipse.fennec.m2x.model.imperativeocl.TryExp;
import org.eclipse.fennec.m2x.model.imperativeocl.UnlinkExp;
import org.eclipse.fennec.m2x.model.imperativeocl.VariableInitExp;
import org.eclipse.fennec.m2x.model.imperativeocl.WhileExp;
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
import org.eclipse.fennec.m2x.model.ocl.IterateExp;
import org.eclipse.fennec.m2x.model.ocl.IteratorExp;
import org.eclipse.fennec.m2x.model.ocl.LetExp;
import org.eclipse.fennec.m2x.model.ocl.LoopExp;
import org.eclipse.fennec.m2x.model.ocl.MapLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.MapLiteralPart;
import org.eclipse.fennec.m2x.model.ocl.MapType;
import org.eclipse.fennec.m2x.model.ocl.NullLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.OclExpression;
import org.eclipse.fennec.m2x.model.ocl.OclFactory;
import org.eclipse.fennec.m2x.model.ocl.OclType;
import org.eclipse.fennec.m2x.model.ocl.OperationCallExp;
import org.eclipse.fennec.m2x.model.ocl.PropertyCallExp;
import org.eclipse.fennec.m2x.model.ocl.RealLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.SequenceType;
import org.eclipse.fennec.m2x.model.ocl.StringLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.TupleLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.TupleLiteralPart;
import org.eclipse.fennec.m2x.model.ocl.TypeExp;
import org.eclipse.fennec.m2x.model.ocl.UnlimitedNaturalLiteralExp;
import org.eclipse.fennec.m2x.model.ocl.Variable;
import org.eclipse.fennec.m2x.model.ocl.VariableExp;
import org.eclipse.fennec.m2x.model.qvtoperational.MappingCallExp;
import org.eclipse.fennec.m2x.model.qvtoperational.MappingOperation;
import org.eclipse.fennec.m2x.model.qvtoperational.ModelType;
import org.eclipse.fennec.m2x.model.qvtoperational.Module;
import org.eclipse.fennec.m2x.model.qvtoperational.ObjectExp;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.model.qvtoperational.QvtOperationalFactory;
import org.eclipse.fennec.m2x.model.qvtoperational.ResolveExp;
import org.eclipse.fennec.m2x.model.qvtoperational.ResolveInExp;
import org.eclipse.fennec.m2x.model.qvtoperational.VarParameter;
import org.eclipse.fennec.m2x.ocl.api.OclStandardLibrary;
import org.eclipse.fennec.m2x.ocl.api.ParseDiagnostic;
import org.eclipse.fennec.m2x.ocl.api.ParseDiagnostics;
import org.eclipse.fennec.m2x.ocl.api.SourcePosition;
import org.eclipse.fennec.m2x.ocl.parser.AbstractExpressionBuilder;
import org.eclipse.fennec.m2x.ocl.parser.typing.OclTypeRules;

/**
 * Visitor that transforms ANTLR4 parse tree nodes into EMF OCL + Imperative OCL AST nodes.
 *
 * <p>Handles all expression-level constructs: OCL expressions (literals, operators,
 * navigation, iterators) and QVT-O imperative expressions (block, while, for, switch,
 * compute, object, mapping call, resolve, try/catch, assert, log, return, break, continue,
 * variable declarations, assignments).
 *
 * <p>Re-implements the OCL expression visitor logic from {@code OclAstBuilder} (which is
 * package-private in {@code ocl.parser}) and adds imperative expression building.
 *
 * @author Data In Motion Consulting
 * @since 1.0
 */
class QvtoExpressionBuilder extends QvtOBaseVisitor<Object> {

	private static final OclFactory OCL = OclFactory.eINSTANCE;
	private static final ImperativeOclFactory IMP = ImperativeOclFactory.eINSTANCE;
	private static final QvtOperationalFactory QVTO = QvtOperationalFactory.eINSTANCE;

	private final EPackage.Registry packageRegistry;
	private final Map<String, Module> importedModuleStubs;
	private final Map<String, EClassifier> localTypes;
	/** The metamodel of each modeltype, by the name it declared: the qualifier of its types. */
	private final Map<String, List<EPackage>> modelTypes;
	private final Map<String, ModelType> declaredModelTypes;
	private final List<Resource.Diagnostic> diagnostics;
	/** Warnings of this parse, reported when the transformation runs (#430). */
	private final List<Resource.Diagnostic> warnings;
	/** Properties that resolved nowhere, checked again once the unit is complete (#430). */
	private final List<UnknownProperty> unknownProperties;
	/** Type names that resolved nowhere, decided once the unit is complete (#66, #484). */
	private final List<UnresolvedType> unresolvedTypes;

	/**
	 * Where the visitor currently is, for problems found while building rather than while reading
	 * tokens. The shared collaborator from {@code ocl.api} — it takes line and column as numbers,
	 * so this bundle needs no dependency on the OCL parser to use it (#110).
	 */
	private final ParseDiagnostics positions = new ParseDiagnostics();

	/**
	 * Node to position, by identity — for diagnostics reported at runtime, which know the node but
	 * not where it stood (#116). Beside the AST, never in it: a compiled expression is shared by
	 * every occurrence of its text.
	 */
	private final Map<EObject, SourcePosition> nodePositions = new IdentityHashMap<>();
	private QvtoEnvironment environment;

	/**
	 * The shared OCL builder (#378): operation calls are resolved and typed through it, and every
	 * OCL node this builder makes is typed by its rules — what QVT-R and MTL use for all their
	 * OCL nodes. Its errors go to this unit's diagnostics.
	 */
	private final AbstractExpressionBuilder support;

	/** What the unit knows, among it the result types of its mappings. */
	private final QvtoScope scope;

	/**
	 * Keeps the diagnostic position with the descent — see {@link ParseDiagnostics}. One override
	 * covers the visitor, because every step into the tree goes through here.
	 */
	/**
	 * Tells this builder where the caller currently is. The unit builder visits declarations
	 * itself and resolves their types through here, so without this the cursor would stand still
	 * at whatever expression was last visited — or at nothing at all.
	 *
	 * @param line   1-based line
	 * @param column 0-based column
	 */
	void positionAt(int line, int column) {
		positions.positionAt(line, column);
		support.positionAt(line, column);
	}

	@Override
	public Object visit(ParseTree tree) {
		if (!(tree instanceof ParserRuleContext context) || context.getStart() == null) {
			return super.visit(tree);
		}
		int line = context.getStart().getLine();
		int column = context.getStart().getCharPositionInLine();
		positions.positionAt(line, column);
		support.positionAt(line, column);
		Object built = super.visit(tree);
		// where the node begins, so a type error about it is reported there (#378)
		support.recordNode(built, line, column);
		if (built instanceof OclExpression expression) {
			// the node's parts are built and typed; what it is itself follows from them
			support.positionAt(line, column);
			support.typeNode(expression);
			typeImperative(expression);
		}
		// The same step that keeps the parse-time cursor also learns which node came out of this
		// piece of text — the one place where both are in hand (#116).
		if (built instanceof EObject node) {
			nodePositions.putIfAbsent(node, new SourcePosition(line, column));
		}
		return built;
	}

	/**
	 * Types the expressions ImperativeOCL and QVT-O add to OCL (QVT v1.3 §8.2.2, §8.2.1.x, #378)
	 * and checks what an assignment or a variable initialization is given against what it is
	 * declared to hold (§8.2.2.10, §8.2.2.11, #339). A node with a type keeps it.
	 */
	private void typeImperative(OclExpression node) {
		if (node.getType() != null) {
			return;
		}
		EClassifier type = switch (node) {
			// statements: "returns null" (§8.2.2.2, §8.2.2.4, §8.2.2.6, §8.2.2.15–§8.2.2.20)
			case BlockExp b -> LIBRARY.oclVoid();
			case WhileExp w -> LIBRARY.oclVoid();
			case ForExp f -> LIBRARY.oclVoid();
			case LogExp l -> LIBRARY.oclVoid();
			case AssertExp a -> LIBRARY.oclVoid();
			case ReturnExp r -> LIBRARY.oclVoid();
			case BreakExp b -> LIBRARY.oclVoid();
			case ContinueExp c -> LIBRARY.oclVoid();
			case RaiseExp r -> LIBRARY.oclVoid();
			case UnlinkExp u -> LIBRARY.oclVoid();
			// §8.2.2.3: the value of the variable at the end of the body
			case ComputeExp compute -> compute.getReturnedElement() != null ? compute.getReturnedElement().getType() : null;
			// §8.2.2.9: the body if the condition holds, else null
			case AltExp alt -> alt.getBody() != null ? alt.getBody().getType() : null;
			case SwitchExp switchExp -> switchType(switchExp);
			case VariableInitExp init -> init.isWithResult() && init.getReferredVariable() != null
					? init.getReferredVariable().getType() : LIBRARY.oclVoid();
			case AssignExp assign -> assign.getValue().size() == 1 ? assign.getValue().get(0).getType() : null;
			case InstantiationExp instantiation -> instantiation.getInstantiatedClass();
			case ResolveExp resolve -> resolveType(resolve);
			case ImperativeIterateExp iterate -> imperativeIterateType(iterate);
			case MappingCallExp call -> mappingResultType(call.getName());
			default -> null;
		};
		if (type != null && node.getType() == null) {
			node.setType(copyType(type));
		}
	}

	private static final OclStandardLibrary LIBRARY = OclStandardLibrary.INSTANCE;

	/** §8.2.2.8: the common supertype of what the alternatives and the else part give. */
	private static EClassifier switchType(SwitchExp switchExp) {
		List<EClassifier> types = new ArrayList<>();
		for (AltExp alternative : switchExp.getAlternativePart()) {
			types.add(alternative.getBody() != null ? alternative.getBody().getType() : null);
		}
		types.add(switchExp.getElsePart() != null ? switchExp.getElsePart().getType() : LIBRARY.oclVoid());
		return OclTypeRules.commonSuperType(types);
	}

	/**
	 * §8.2.2.10: "The initializer must … conform to any explicit Variable type". Checked where the
	 * declaration is built, which is not always through {@link #visit}.
	 */
	private void checkVariableInit(Variable variable) {
		OclExpression value = variable.getOwnedInit();
		if (value != null && variable.getType() != null && value.getType() != null
				&& !OclTypeRules.conformsTo(value.getType(), variable.getType())) {
			support.addTypeFinding("The variable '" + variable.getName() + "' is declared as "
					+ OclTypeRules.nameOf(variable.getType()) + " but initialized with a "
					+ OclTypeRules.nameOf(value.getType()));
		}
	}

	/**
	 * §8.2.2.11: "the type of the LHS is unchanged by the assignment". A value that cannot be the
	 * LHS's — a collection for a single-valued target, an element of the wrong type — is a type
	 * error (#339).
	 */
	private void checkAssignment(AssignExp assign) {
		OclExpression left = assign.getLeft();
		EClassifier target = left != null ? OclTypeRules.normalize(left.getType()) : null;
		EClassifier valueType = null;
		for (OclExpression value : assign.getValue()) {
			valueType = OclTypeRules.normalize(value.getType());
			if (target == null || valueType == null) {
				continue;
			}
			if (target instanceof CollectionType collection) {
				// a collection target takes elements and collections of them (§8.2.2.11 flattening)
				EClassifier element = valueType instanceof CollectionType given ? given.getElementType() : valueType;
				if (!OclTypeRules.conformsTo(element, collection.getElementType())) {
					support.addTypeFinding("A " + describe(valueType, target) + " cannot be assigned to a "
							+ describe(target, valueType));
				}
			} else if (valueType instanceof CollectionType) {
				support.addTypeFinding("A " + OclTypeRules.nameOf(valueType)
						+ " cannot be assigned to a single-valued " + OclTypeRules.nameOf(target));
			} else if (!OclTypeRules.conformsTo(valueType, target)) {
				support.addTypeFinding("A " + describe(valueType, target) + " cannot be assigned to a "
						+ describe(target, valueType));
			}
		}
	}

	/**
	 * How a message names a type beside another: by its simple name, unless the other's reads the
	 * same — "A Kind cannot be assigned to a Kind" leaves the reader none the wiser about which
	 * two enumerations are meant (#451).
	 */
	private static String describe(EClassifier type, EClassifier other) {
		String name = OclTypeRules.nameOf(type);
		if (type.getEPackage() == null || !name.equals(OclTypeRules.nameOf(other))) {
			return name;
		}
		return qualified(type);
	}

	/**
	 * §8.2.2.x ResolveExp/ResolveInExp: the target's type, or the mapping's result type for a
	 * resolveIn without target; a Sequence of it unless {@code one}. Without either the resolved
	 * type is Object, whose values this parser knows nothing about.
	 */
	private EClassifier resolveType(ResolveExp resolve) {
		EClassifier resolved = resolve.getTarget() != null ? resolve.getTarget().getType() : null;
		if (resolved == null && resolve instanceof ResolveInExp resolveIn && resolveIn.getInMapping() != null
				&& resolveIn.getInMapping().getResult().size() == 1) {
			resolved = resolveIn.getInMapping().getResult().get(0).getEType();
		}
		if (resolve.isOne()) {
			return resolved;
		}
		return OclTypeRules.collectionType(CollectionKind.SEQUENCE, copyType(resolved));
	}

	/**
	 * §8.2.2.7: xcollect gives a Sequence of the body's values, xselect a Sequence of the source's
	 * elements — of the type a TypeExp condition names — and the *One variants a single one;
	 * xcollectselect gives what its target variable holds.
	 */
	private EClassifier imperativeIterateType(ImperativeIterateExp iterate) {
		String name = iterate.getName();
		if (name == null) {
			return null;
		}
		EClassifier element = switch (name) {
			case "xcollect" -> iterate.getOwnedBody() != null ? flatElement(iterate.getOwnedBody().getType()) : null;
			case "xselect", "xselectOne" -> iterate.getCondition() instanceof TypeExp typeExp
					? typeExp.getReferredType() : inferElementType(iterate.getOwnedSource());
			case "xcollectselect", "xcollectselectOne" -> iterate.getTarget() != null ? iterate.getTarget().getType()
					: null;
			default -> null;
		};
		if (name.endsWith("One")) {
			return element;
		}
		return OclTypeRules.collectionType(CollectionKind.SEQUENCE, copyType(element));
	}

	private static EClassifier flatElement(EClassifier type) {
		EClassifier t = OclTypeRules.normalize(type);
		return t instanceof CollectionType c ? c.getElementType() : type;
	}

	/** The result type of the mappings of that name, where they all declare the same one. */
	private EClassifier mappingResultType(String name) {
		List<EClassifier> types = scope.mappingResults().get(name);
		return types == null || types.isEmpty() ? null : OclTypeRules.commonSuperType(types);
	}

	/**
	 * Where each node this builder produced stood in the source.
	 *
	 * @return the positions, by node identity
	 */
	Map<EObject, SourcePosition> getNodePositions() {
		return nodePositions;
	}

	/**
	 * Creates an expression builder for one unit.
	 *
	 * @param environment the variable environment of the place the expression stands in
	 * @param packageRegistry the metamodels names are resolved against
	 * @param scope what the unit knows so far, shared with the unit builder so that it
	 *        survives this builder being recreated mid-unit
	 */
	QvtoExpressionBuilder(QvtoEnvironment environment, EPackage.Registry packageRegistry,
			QvtoScope scope) {
		this.scope = Objects.requireNonNull(scope, "scope must not be null");
		this.declaredPackages = scope.declaredPackages();
		this.localTypes = scope.localTypes();
		this.modelTypes = scope.modelTypes();
		this.declaredModelTypes = scope.declaredModelTypes();
		this.diagnostics = scope.diagnostics();
		this.warnings = scope.warnings();
		this.unknownProperties = scope.unknownProperties();
		this.unresolvedTypes = scope.unresolvedTypes();
		this.importedModuleStubs = scope.importedModuleStubs();
		this.environment = Objects.requireNonNull(environment,
				"environment must not be null");
		this.packageRegistry = packageRegistry;
		this.support = new AbstractExpressionBuilder(EcorePackage.Literals.EOBJECT, packageRegistry);
		support.setDiagnosticSink(diagnostics::add);
		support.setWarningSink(warnings::add);
		support.setVariableLookup(name -> this.environment.lookup(name).isPresent());
		// §8.4.5(2): an element or a collection may stand as a condition
		support.setImplicitConditions(true);
		support.useSignatures(QvtoLibrarySignatures.QVTO);
		support.declareTypeArgumentOperations(TYPE_ARGUMENT_OPERATIONS);
		support.declareDefinitions(scope.definitions());
		// helpers of an imported unit are not known here: one may share a library name (#378)
		support.setOpenOperationScope(!scope.importedModuleStubs().isEmpty());
	}

	// ==================== OCL Literals ====================

	@Override
	public IntegerLiteralExp visitIntegerLiteral(QvtOParser.IntegerLiteralContext ctx) {
		return integerLiteral(ctx.INTEGER_LITERAL().getText(), ctx.getStart());
	}

	@Override
	public RealLiteralExp visitRealLiteral(QvtOParser.RealLiteralContext ctx) {
		RealLiteralExp exp = OCL.createRealLiteralExp();
		exp.setRealSymbol(Double.parseDouble(ctx.REAL_LITERAL().getText()));
		return exp;
	}

	@Override
	public StringLiteralExp visitStringLiteral(QvtOParser.StringLiteralContext ctx) {
		StringLiteralExp exp = OCL.createStringLiteralExp();
		// stringLiteral_ rule: (STRING_LITERAL | DOUBLE_QUOTED_STRING)+
		// Adjacent tokens are concatenated in order (Eclipse multilineStrings_262733)
		QvtOParser.StringLiteral_Context strCtx = ctx.stringLiteral_();
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < strCtx.getChildCount(); i++) {
			String text = strCtx.getChild(i).getText();
			sb.append(unescapeString(text.substring(1, text.length() - 1)));
		}
		exp.setStringSymbol(sb.toString());
		return exp;
	}

	@Override
	public BooleanLiteralExp visitTrueLiteral(QvtOParser.TrueLiteralContext ctx) {
		BooleanLiteralExp exp = OCL.createBooleanLiteralExp();
		exp.setBooleanSymbol(true);
		return exp;
	}

	@Override
	public BooleanLiteralExp visitFalseLiteral(QvtOParser.FalseLiteralContext ctx) {
		BooleanLiteralExp exp = OCL.createBooleanLiteralExp();
		exp.setBooleanSymbol(false);
		return exp;
	}

	@Override
	public NullLiteralExp visitNullLiteral(QvtOParser.NullLiteralContext ctx) {
		return OCL.createNullLiteralExp();
	}

	@Override
	public InvalidLiteralExp visitInvalidLiteral(QvtOParser.InvalidLiteralContext ctx) {
		return OCL.createInvalidLiteralExp();
	}

	@Override
	public UnlimitedNaturalLiteralExp visitUnlimitedNaturalLiteral(
			QvtOParser.UnlimitedNaturalLiteralContext ctx) {
		UnlimitedNaturalLiteralExp exp = OCL.createUnlimitedNaturalLiteralExp();
		exp.setUnlimitedNaturalSymbol(-1L);
		return exp;
	}

	// ==================== Simple Literals (Dict keys, §8.4.7) ====================

	@Override
	public IntegerLiteralExp visitSimpleLitInt(QvtOParser.SimpleLitIntContext ctx) {
		return integerLiteral(ctx.INTEGER_LITERAL().getText(), ctx.getStart());
	}

	@Override
	public RealLiteralExp visitSimpleLitReal(QvtOParser.SimpleLitRealContext ctx) {
		RealLiteralExp exp = OCL.createRealLiteralExp();
		exp.setRealSymbol(Double.parseDouble(ctx.REAL_LITERAL().getText()));
		return exp;
	}

	@Override
	public StringLiteralExp visitSimpleLitString(QvtOParser.SimpleLitStringContext ctx) {
		StringLiteralExp exp = OCL.createStringLiteralExp();
		QvtOParser.StringLiteral_Context strCtx = ctx.stringLiteral_();
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < strCtx.getChildCount(); i++) {
			String text = strCtx.getChild(i).getText();
			sb.append(unescapeString(text.substring(1, text.length() - 1)));
		}
		exp.setStringSymbol(sb.toString());
		return exp;
	}

	@Override
	public BooleanLiteralExp visitSimpleLitTrue(QvtOParser.SimpleLitTrueContext ctx) {
		BooleanLiteralExp exp = OCL.createBooleanLiteralExp();
		exp.setBooleanSymbol(true);
		return exp;
	}

	@Override
	public BooleanLiteralExp visitSimpleLitFalse(QvtOParser.SimpleLitFalseContext ctx) {
		BooleanLiteralExp exp = OCL.createBooleanLiteralExp();
		exp.setBooleanSymbol(false);
		return exp;
	}

	@Override
	public NullLiteralExp visitSimpleLitNull(QvtOParser.SimpleLitNullContext ctx) {
		return OCL.createNullLiteralExp();
	}

	@Override
	public UnlimitedNaturalLiteralExp visitSimpleLitUnlimited(
			QvtOParser.SimpleLitUnlimitedContext ctx) {
		UnlimitedNaturalLiteralExp exp = OCL.createUnlimitedNaturalLiteralExp();
		exp.setUnlimitedNaturalSymbol(-1L);
		return exp;
	}

	// ==================== Path Name Resolution ====================

	@Override
	public OclExpression visitPathNameExp(QvtOParser.PathNameExpContext ctx) {
		List<String> segments = pathNameSegments(ctx.pathName());

		if (segments.size() == 1) {
			String name = segments.get(0);
			return environment.lookup(name)
					.<OclExpression>map(this::createVariableExp)
					.or(() -> resolveOnImplicitIterator(name))
					.orElseGet(() -> resolveImplicitProperty(name));
		}

		if (segments.size() == 2) {
			EnumLiteralExp enumExp = tryResolveEnumLiteral(segments);
			if (enumExp != null) {
				return enumExp;
			}
		}

		if (segments.size() >= 3) {
			// §7.5.7: in pkg::Enum::LITERAL the segments before the last name the enumeration
			// and the last one of its literals. Read whole, the path was looked up as a type
			// and reported as an unknown one, where the OCL engine resolves it (#451).
			OclExpression literal = qualifiedEnumLiteral(segments);
			if (literal != null) {
				return literal;
			}
		}

		return resolveQualifiedName(segments);
	}

	// ==================== Collection Literals ====================

	@Override
	public CollectionLiteralExp visitCollectionLit(QvtOParser.CollectionLitContext ctx) {
		return (CollectionLiteralExp) visit(ctx.collectionLiteral());
	}

	@Override
	public CollectionLiteralExp visitCollectionLiteral(QvtOParser.CollectionLiteralContext ctx) {
		CollectionLiteralExp exp = OCL.createCollectionLiteralExp();
		exp.setKind(resolveCollectionKind(ctx.collectionKind().getText()));
		if (ctx.collectionLiteralPart() != null) {
			for (QvtOParser.CollectionLiteralPartContext partCtx : ctx.collectionLiteralPart()) {
				exp.getOwnedParts().add(visitCollectionLiteralPart(partCtx));
			}
		}
		return exp;
	}

	@Override
	public CollectionLiteralPart visitCollectionLiteralPart(
			QvtOParser.CollectionLiteralPartContext ctx) {
		if (ctx.expression().size() == 2) {
			CollectionRange range = OCL.createCollectionRange();
			range.setOwnedFirst((OclExpression) visit(ctx.expression(0)));
			range.setOwnedLast((OclExpression) visit(ctx.expression(1)));
			return range;
		}
		CollectionItem item = OCL.createCollectionItem();
		item.setOwnedItem((OclExpression) visit(ctx.expression(0)));
		return item;
	}

	// ==================== Tuple Literals ====================

	@Override
	public TupleLiteralExp visitTupleLit(QvtOParser.TupleLitContext ctx) {
		return (TupleLiteralExp) visit(ctx.tupleLiteral());
	}

	@Override
	public TupleLiteralExp visitTupleLiteral(QvtOParser.TupleLiteralContext ctx) {
		TupleLiteralExp exp = OCL.createTupleLiteralExp();
		for (QvtOParser.TupleLiteralPartContext partCtx : ctx.tupleLiteralPart()) {
			TupleLiteralPart part = OCL.createTupleLiteralPart();
			part.setName(qvtoIdentifierText(partCtx.qvtoIdentifier()));
			if (partCtx.typeExpression() != null) {
				part.setType(resolveTypeExpression(partCtx.typeExpression()));
			}
			part.setOwnedInit((OclExpression) visit(partCtx.expression()));
			exp.getOwnedParts().add(part);
		}
		return exp;
	}

	// ==================== Map Literals ====================

	@Override
	public MapLiteralExp visitMapLit(QvtOParser.MapLitContext ctx) {
		return (MapLiteralExp) visit(ctx.mapLiteral());
	}

	@Override
	public MapLiteralExp visitMapLiteral(QvtOParser.MapLiteralContext ctx) {
		MapLiteralExp exp = OCL.createMapLiteralExp();
		if (ctx.mapLiteralPart() != null) {
			for (QvtOParser.MapLiteralPartContext partCtx : ctx.mapLiteralPart()) {
				MapLiteralPart part = OCL.createMapLiteralPart();
				part.setOwnedKey((OclExpression) visit(partCtx.expression(0)));
				part.setOwnedValue((OclExpression) visit(partCtx.expression(1)));
				exp.getOwnedParts().add(part);
			}
		}
		return exp;
	}

	// §8.2.2.27: Dict literal — desugars to MapLiteralExp (D26)
	@Override
	public MapLiteralExp visitDictLit(QvtOParser.DictLitContext ctx) {
		return visitDictLiteral(ctx.dictLiteral());
	}

	public MapLiteralExp visitDictLiteral(QvtOParser.DictLiteralContext ctx) {
		MapLiteralExp exp = OCL.createMapLiteralExp();
		if (ctx.dictLiteralPart() != null) {
			for (QvtOParser.DictLiteralPartContext partCtx : ctx.dictLiteralPart()) {
				MapLiteralPart part = OCL.createMapLiteralPart();
				part.setOwnedKey((OclExpression) visit(partCtx.key));
				part.setOwnedValue((OclExpression) visit(partCtx.value));
				exp.getOwnedParts().add(part);
			}
		}
		return exp;
	}

	// ==================== Unary Expressions ====================

	@Override
	public OperationCallExp visitNotExp(QvtOParser.NotExpContext ctx) {
		return createUnaryOperation("not", (OclExpression) visit(ctx.expression()));
	}

	@Override
	public OperationCallExp visitUnaryMinusExp(QvtOParser.UnaryMinusExpContext ctx) {
		return createUnaryOperation("-", (OclExpression) visit(ctx.expression()));
	}

	// §8.4.4 item 1: #Type → oclIsKindOf(Type) shorthand
	// The operand (type) becomes the argument; source is implicit (iterator variable / self).
	@Override
	public OperationCallExp visitHashExp(QvtOParser.HashExpContext ctx) {
		OclExpression typeArg = buildTypeArgument(ctx.expression());
		return createShorthandTypeCheck("oclIsKindOf", typeArg);
	}

	// §8.4.4 item 2: ##Type → oclIsTypeOf(Type) shorthand
	@Override
	public OperationCallExp visitDoubleHashExp(QvtOParser.DoubleHashExpContext ctx) {
		OclExpression typeArg = buildTypeArgument(ctx.expression());
		return createShorthandTypeCheck("oclIsTypeOf", typeArg);
	}

	// §8.4.4 item 3: *"stereotype" → stereotypedBy("stereotype") shorthand (UML-specific)
	@Override
	public OperationCallExp visitUnaryStarExp(QvtOParser.UnaryStarExpContext ctx) {
		OclExpression operand = (OclExpression) visit(ctx.expression());
		return createShorthandTypeCheck("stereotypedBy", operand);
	}

	/**
	 * Creates an OperationCallExp with no explicit source and the operand as argument.
	 * Used for §8.4.4 shorthand operators (#, ##, *) where the source is implicit
	 * (iterator variable in select/reject context, or self).
	 */
	private OperationCallExp createShorthandTypeCheck(String opName, OclExpression argument) {
		OperationCallExp exp = OCL.createOperationCallExp();
		exp.setName(opName);
		exp.getOwnedArguments().add(argument);
		// No explicit source — evaluator will use iterator variable or self
		return exp;
	}

	/**
	 * Resolves the expression after # or ## as a type reference.
	 * If the expression is a path name that resolves to a known EClassifier, returns a TypeExp.
	 * Otherwise falls back to visiting the expression normally.
	 */
	private OclExpression buildTypeArgument(QvtOParser.ExpressionContext exprCtx) {
		TypeExp typeExp = tryBuildTypeCondition(exprCtx);
		if (typeExp != null) {
			return typeExp;
		}
		return (OclExpression) visit(exprCtx);
	}

	// ==================== Binary Expressions ====================

	@Override
	public OperationCallExp visitMultExp(QvtOParser.MultExpContext ctx) {
		return createBinaryOperation(ctx.op.getText(),
				(OclExpression) visit(ctx.expression(0)),
				(OclExpression) visit(ctx.expression(1)));
	}

	@Override
	public OperationCallExp visitAddExp(QvtOParser.AddExpContext ctx) {
		return createBinaryOperation(ctx.op.getText(),
				(OclExpression) visit(ctx.expression(0)),
				(OclExpression) visit(ctx.expression(1)));
	}

	@Override
	public OperationCallExp visitCompareExp(QvtOParser.CompareExpContext ctx) {
		return createBinaryOperation(ctx.op.getText(),
				(OclExpression) visit(ctx.expression(0)),
				(OclExpression) visit(ctx.expression(1)));
	}

	@Override
	public OperationCallExp visitEqualityExp(QvtOParser.EqualityExpContext ctx) {
		// §8.4.4: '!=' is a synonym for '<>', '==' is a synonym for '=' — normalize for OCL engine
		String rawOp = ctx.op.getText();
		String op = switch (rawOp) {
			case "!=" -> "<>";
			case "==" -> "=";
			default -> rawOp;
		};
		return createBinaryOperation(op,
				(OclExpression) visit(ctx.expression(0)),
				(OclExpression) visit(ctx.expression(1)));
	}

	@Override
	public OperationCallExp visitAndExp(QvtOParser.AndExpContext ctx) {
		return createBinaryOperation("and",
				(OclExpression) visit(ctx.expression(0)),
				(OclExpression) visit(ctx.expression(1)));
	}

	@Override
	public OperationCallExp visitOrExp(QvtOParser.OrExpContext ctx) {
		return createBinaryOperation("or",
				(OclExpression) visit(ctx.expression(0)),
				(OclExpression) visit(ctx.expression(1)));
	}

	@Override
	public OperationCallExp visitXorExp(QvtOParser.XorExpContext ctx) {
		return createBinaryOperation("xor",
				(OclExpression) visit(ctx.expression(0)),
				(OclExpression) visit(ctx.expression(1)));
	}

	@Override
	public OperationCallExp visitImpliesExp(QvtOParser.ImpliesExpContext ctx) {
		return createBinaryOperation("implies",
				(OclExpression) visit(ctx.expression(0)),
				(OclExpression) visit(ctx.expression(1)));
	}

	// §8.2.2.4: AssignExp — assignment as expression (e.g., inside if-then-endif)
	@Override
	public OclExpression visitAssignExp(QvtOParser.AssignExpContext ctx) {
		OclExpression left = objectBodyProperty(ctx.expression(0))
				.orElseGet(() -> (OclExpression) visit(ctx.expression(0)));
		OclExpression right = (OclExpression) visit(ctx.expression(1));

		// var x := expr → combine into VariableInitExp with init
		if (left instanceof VariableInitExp varInit) {
			Variable variable = varInit.getReferredVariable();
			variable.setOwnedInit(right);
			if (variable.getType() == null && right != null && right.getType() != null) {
				variable.setType(copyType(right.getType()));
			}
			positionAt(ctx.getStart().getLine(), ctx.getStart().getCharPositionInLine());
			checkVariableInit(variable);
			return varInit;
		}

		// §8.2.2.11: optional 'default' clause
		OclExpression defaultValue = ctx.defaultValue != null
				? (OclExpression) visit(ctx.defaultValue) : null;
		AssignExp assign = buildAssignment(left, right, ctx.assignOp().getText(), defaultValue);
		// §8.2.2.11: "feature := { self.attribute; self.operation; }" — a complex assignment, whose
		// values are the expressions of the braces; 'do { … }' stays a block, whose value is
		// null (§8.2.2.2) (#339)
		if (right instanceof BlockExp block && ctx.expression(1) instanceof QvtOParser.PrimaryExpContext primaryExp
				&& primaryExp.primaryExpression() instanceof QvtOParser.BlockPrimaryContext primary
				&& isBareBlock(primary.blockExp())) {
			assign.getValue().clear();
			assign.getValue().addAll(block.getBody());
		}
		positionAt(ctx.getStart().getLine(), ctx.getStart().getCharPositionInLine());
		checkAssignment(assign);
		return assign;
	}

	/**
	 * §8.2.1.24: a body that populates an object — an object expression's, and through §8.1.6 a
	 * mapping's population section or a constructor's — makes an unqualified name on the left of
	 * an assignment a property of that object, not a variable of that name in scope outside the
	 * body (#467, #497). The right-hand side is untouched: there the name is read, and the
	 * variable it names is what it reads.
	 *
	 * @param ctx the left-hand side, as written
	 * @return the property, or empty where the name is not one of the object's
	 */
	private Optional<OclExpression> objectBodyProperty(QvtOParser.ExpressionContext ctx) {
		String name = bareName(ctx);
		if (name == null) {
			return Optional.empty();
		}
		return environment.objectBodyTarget(name)
				.filter(target -> target.getType() instanceof EClass eClass
						&& eClass.getEStructuralFeature(name) != null)
				.map(target -> implicitProperty(target, name));
	}

	/**
	 * Builds the contents of a body that populates an object: §8.1.6 makes a mapping's population
	 * section an object expression on its result, and a constructor body populates its own, so an
	 * unqualified name on the left of an assignment there is a property of it (#497).
	 *
	 * @param target the variable bound to the object the body populates; {@code null} builds in
	 *        the scope as it stands
	 * @param build what reads the body
	 */
	void populating(Variable target, Runnable build) {
		QvtoEnvironment saved = this.environment;
		if (target != null) {
			this.environment = saved.nestedObjectBody(target);
		}
		try {
			build.run();
		} finally {
			this.environment = saved;
		}
	}

	/** The single name of an expression that is nothing else, or {@code null}. */
	private String bareName(QvtOParser.ExpressionContext ctx) {
		if (ctx instanceof QvtOParser.PrimaryExpContext primary
				&& primary.primaryExpression() instanceof QvtOParser.PathNameExpContext pathNameExp) {
			List<String> segments = pathNameSegments(pathNameExp.pathName());
			return segments.size() == 1 ? segments.get(0) : null;
		}
		return null;
	}

	/** A block written as braces alone, not {@code do { … }}. */
	private static boolean isBareBlock(QvtOParser.BlockExpContext ctx) {
		return "{".equals(ctx.getStart().getText());
	}

	// ==================== Navigation ====================

	@Override
	public OclExpression visitNavigationExp(QvtOParser.NavigationExpContext ctx) {
		OclExpression source = (OclExpression) visit(ctx.expression());
		boolean isSafe = ctx.getChild(1).getText().equals("?.");

		QvtOParser.PropertyOrCallSuffixContext suffix = ctx.propertyOrCallSuffix();
		if (suffix instanceof QvtOParser.MappingCallSuffixContext mapCtx) {
			return createDotMappingCall(source, mapCtx, isSafe);
		} else if (suffix instanceof QvtOParser.ResolveCallSuffixContext resCtx) {
			return createDotResolveCall(source, resCtx);
		} else if (suffix instanceof QvtOParser.ResolveInCallSuffixContext resInCtx) {
			return createDotResolveInCall(source, resInCtx);
		} else if (suffix instanceof QvtOParser.PropertySuffixContext propCtx) {
			// §8.1.18: this.propName → desugar to variable access for module properties
			if (source instanceof VariableExp ve && "this".equals(ve.getReferredVariable().getName())) {
				String propName = qvtoIdentifierText(propCtx.qvtoIdentifier());
				Variable propVar = OCL.createVariable();
				propVar.setName(propName);
				return createVariableExp(propVar);
			}
			return createPropertyCall(source, propCtx, isSafe);
		} else if (suffix instanceof QvtOParser.DotCallSuffixContext callCtx) {
			return createDotOperationCall(source, callCtx, isSafe);
		}
		return source;
	}

	@Override
	public OclExpression visitArrowExp(QvtOParser.ArrowExpContext ctx) {
		OclExpression source = (OclExpression) visit(ctx.expression());
		String arrowText = ctx.getChild(1).getText();
		boolean isSafe = "?->".equals(arrowText);
		boolean isNot = "!->".equals(arrowText);

		QvtOParser.IteratorOrOperationCallContext call = ctx.iteratorOrOperationCall();
		OclExpression result;
		if (call instanceof QvtOParser.ForEachCallContext forCtx) {
			result = createForEachArrowCall(source, forCtx);
		} else if (call instanceof QvtOParser.IteratorCallContext iterCtx) {
			result = createIteratorExp(source, iterCtx, isSafe);
		} else if (call instanceof QvtOParser.IterateCallContext iterateCtx) {
			result = createIterateExp(source, iterateCtx, isSafe);
		} else if (call instanceof QvtOParser.CollectionOperationCallContext opCtx) {
			result = createCollectionOperation(source, opCtx, isSafe);
		} else if (call instanceof QvtOParser.ArrowResolveCallContext resCtx) {
			result = createArrowResolveCall(source, resCtx);
		} else if (call instanceof QvtOParser.ArrowResolveInCallContext resInCtx) {
			result = createArrowResolveInCall(source, resInCtx);
		} else if (call instanceof QvtOParser.ArrowPropertyCallContext propCtx) {
			// §8.2.2.7: list->prop = list->xcollect(i | i.prop) — collect shorthand
			result = createXcollectPropertyCall(source, propCtx);
		} else if (call instanceof QvtOParser.ArrowMappingCallContext mapCtx) {
			// §8.2.2.7: list->map f() — mapping call on collection
			result = createArrowMappingCallOnCollection(source, mapCtx);
		} else if (call instanceof QvtOParser.ArrowMappingIteratorCallContext mapCtx) {
			// §8.4.7, §8.2.1.21: list->xmap(i) i.m() — the declarator names the iterator
			result = createArrowMappingIteratorCall(source, mapCtx);
		} else if (call instanceof QvtOParser.ArrowNewCallContext newCtx) {
			// §8.1.8, §8.2.2.22: list->new(a) T(args) = list->xcollect(a | new T(args))
			result = createArrowNewCall(source, newCtx);
		} else if (call instanceof QvtOParser.ArrowObjectCallContext objCtx) {
			// §8.4.7: coll->object(x:T) Type { ... } = coll->collect(x | object Type { ... })
			result = createArrowObjectCall(source, objCtx);
		} else if (call instanceof QvtOParser.ArrowSwitchCallContext switchCtx) {
			// §8.2.2.8: coll->switch(i) { ... } = coll->xcollect(i | switch { ... })
			result = createArrowSwitchCall(source, switchCtx);
		} else {
			result = source;
		}

		// OCL v2.4 §9.3.35 [B]: an arrow call on a single object is evaluated as if the source
		// were oclAsSet(), and the evaluator can only know that if the AST says so. QVT-O never
		// recorded it — the marker lived in the OCL expression builder, which this parser does
		// not use — so `p->size()` on one object failed with "Unknown operation" (#171).
		if (result instanceof CallExp arrowCall) {
			arrowCall.setIsArrow(true);
		}

		// §8.4.4: !-> negates the result of the arrow operation
		if (isNot) {
			return createUnaryOperation("not", result);
		}
		return result;
	}

	// ==================== Xselect [Type] (§8.2.2.7) ====================

	@Override
	public OclExpression visitXselectExp(QvtOParser.XselectExpContext ctx) {
		OclExpression source = (OclExpression) visit(ctx.expression(0));

		// Determine iterator variable name
		String iterName = ctx.xselectIter != null
				? qvtoIdentifierText(ctx.xselectIter)
				: "_xsel_it";

		// §8.2.2.7: If condition is a TypeExp, reinterpret as oclIsKindOf(Type)
		QvtOParser.ExpressionContext conditionCtx = ctx.xselectCondition;
		TypeExp typeCondition = tryBuildShorthandTypeCondition(conditionCtx, iterName);

		// §8.2.2.7: this is xselect, not an OCL select — an imperative loop, so the AST says so
		ImperativeIterateExp selectExp = IMP.createImperativeIterateExp();
		selectExp.setOwnedSource(source);
		selectExp.setName("xselect");

		Variable iterVar = OCL.createVariable();
		iterVar.setName(iterName);
		EClassifier elementType = inferElementType(source);
		if (elementType != null) {
			iterVar.setType(elementType);
		}
		selectExp.getOwnedIterators().add(iterVar);

		// Register iterator in environment for condition evaluation
		QvtoEnvironment savedEnv = this.environment;
		this.environment = this.environment.nested(iterVar);

		if (typeCondition != null) {
			selectExp.setCondition(isKindOf(iterVar, typeCondition));
			// §8.2.2.7 "Type re-casting": a Sequence of the type the condition names
			selectExp.setType(OclTypeRules.collectionType(CollectionKind.SEQUENCE, typeCondition.getReferredType()));
		} else {
			OclExpression condition = (OclExpression) visit(conditionCtx);
			selectExp.setCondition(condition);
		}

		this.environment = savedEnv;
		return selectExp;
	}

	@Override
	public OclExpression visitXselectOneExp(QvtOParser.XselectOneExpContext ctx) {
		// §8.2.2.7: list![condition] = xselectOne — returns first matching element
		OclExpression source = (OclExpression) visit(ctx.expression(0));

		// §8.2.2.7: "these shorthand conventions apply also to ... xselectOne", the type form
		// included — list![T] is the first T, as list[T] is all of them (#298)
		String iterName = ctx.xselectOneIter != null
				? qvtoIdentifierText(ctx.xselectOneIter)
				: "_xsel1_it";
		TypeExp typeCondition = tryBuildShorthandTypeCondition(ctx.xselectOneCondition, iterName);

		// §8.2.2.7: this is xselectOne — the first match, and never a null (which is where it
		// differs from OCL's any)
		ImperativeIterateExp anyExp = IMP.createImperativeIterateExp();
		anyExp.setOwnedSource(source);
		anyExp.setName("xselectOne");

		Variable iterVar = OCL.createVariable();
		iterVar.setName(iterName);
		EClassifier elementType = inferElementType(source);
		if (elementType != null) {
			iterVar.setType(elementType);
		}
		anyExp.getOwnedIterators().add(iterVar);

		QvtoEnvironment savedEnv = this.environment;
		this.environment = this.environment.nested(iterVar);

		OclExpression condition;
		if (typeCondition != null) {
			condition = isKindOf(iterVar, typeCondition);
			// §8.2.2.7 "Type re-casting": an instance of the type the condition names
			anyExp.setType(typeCondition.getReferredType());
		} else {
			condition = (OclExpression) visit(ctx.xselectOneCondition);
		}

		this.environment = savedEnv;

		anyExp.setCondition(condition);
		return anyExp;
	}

	/**
	 * The condition of the type form {@code list[T]} / {@code list![T]}: the iterator is a T.
	 */
	private static OperationCallExp isKindOf(Variable iterVar, TypeExp type) {
		OperationCallExp oclIsKindOf = OCL.createOperationCallExp();
		oclIsKindOf.setName("oclIsKindOf");
		VariableExp iterRef = OCL.createVariableExp();
		iterRef.setReferredVariable(iterVar);
		oclIsKindOf.setOwnedSource(iterRef);
		oclIsKindOf.getOwnedArguments().add(type);
		return oclIsKindOf;
	}

	/**
	 * Try to interpret an expression context as a type reference for xselect.
	 * Returns a TypeExp if the expression is a simple path name that resolves to a type,
	 * null otherwise.
	 */
	/**
	 * The type form of the shorthands {@code list[T]} and {@code list![T]} (§8.2.2.7). They share
	 * their notation with {@code list[condition]}, so a simple name is the type form only if it
	 * names a type — not when it is a variable in scope or the shorthand's own iterator, and not
	 * when it names nothing, which the condition reports like any unknown name (#312).
	 */
	private TypeExp tryBuildShorthandTypeCondition(QvtOParser.ExpressionContext exprCtx,
			String iteratorName) {
		if (exprCtx instanceof QvtOParser.PrimaryExpContext primaryCtx
				&& primaryCtx.primaryExpression() instanceof QvtOParser.PathNameExpContext pathCtx) {
			List<String> segments = pathNameSegments(pathCtx.pathName());
			if (segments.size() == 1) {
				String name = segments.get(0);
				if (name.equals(iteratorName) || environment.lookup(name).isPresent()) {
					return null;
				}
				EClassifier classifier = findClassifier(name);
				if (classifier == null) {
					return null;
				}
				TypeExp typeExp = OCL.createTypeExp();
				typeExp.setReferredType(classifier);
				return typeExp;
			}
		}
		return tryBuildTypeCondition(exprCtx);
	}

	private TypeExp tryBuildTypeCondition(QvtOParser.ExpressionContext exprCtx) {
		// Unwrap: expression → primaryExpression → pathNameExp
		if (exprCtx instanceof QvtOParser.PrimaryExpContext primaryCtx) {
			if (primaryCtx.primaryExpression() instanceof QvtOParser.PathNameExpContext pathCtx) {
				List<String> segments = pathNameSegments(pathCtx.pathName());
				EClassifier classifier = resolveClassifier(segments);
				if (classifier != null) {
					TypeExp typeExp = OCL.createTypeExp();
					typeExp.setReferredType(classifier);
					return typeExp;
				}
			}
		}
		return null;
	}

	// ==================== If / Let ====================

	// §8.2.2.8: imperative if — else is optional (extends OCL where else is mandatory)
	@Override
	public IfExp visitIfExp(QvtOParser.IfExpContext ctx) {
		IfExp ifExp = OCL.createIfExp();
		ifExp.setOwnedCondition((OclExpression) visit(ctx.condition));
		ifExp.setOwnedThen((OclExpression) visit(ctx.thenExp));

		if (ctx.elseIfCondition != null && !ctx.elseIfCondition.isEmpty()) {
			IfExp current = ifExp;
			for (int i = 0; i < ctx.elseIfCondition.size(); i++) {
				IfExp nested = OCL.createIfExp();
				nested.setOwnedCondition((OclExpression) visit(ctx.elseIfCondition.get(i)));
				nested.setOwnedThen((OclExpression) visit(ctx.elseIfExp.get(i)));
				current.setOwnedElse(nested);
				current = nested;
			}
			if (ctx.elseExp != null) {
				current.setOwnedElse((OclExpression) visit(ctx.elseExp));
			}
		} else if (ctx.elseExp != null) {
			ifExp.setOwnedElse((OclExpression) visit(ctx.elseExp));
		}
		// When else is absent, ownedElse stays null — engine returns null for false condition
		return ifExp;
	}

	@Override
	public IfExp visitImperativeIfExp(QvtOParser.ImperativeIfExpContext ctx) {
		IfExp ifExp = OCL.createIfExp();
		ifExp.setOwnedCondition((OclExpression) visit(ctx.impCondition));
		ifExp.setOwnedThen(buildBlock(ctx.thenBlock));

		if (ctx.elifCondition != null && !ctx.elifCondition.isEmpty()) {
			IfExp current = ifExp;
			for (int i = 0; i < ctx.elifCondition.size(); i++) {
				IfExp nested = OCL.createIfExp();
				nested.setOwnedCondition((OclExpression) visit(ctx.elifCondition.get(i)));
				nested.setOwnedThen(buildBlock(ctx.elifBlock.get(i)));
				current.setOwnedElse(nested);
				current = nested;
			}
			if (ctx.elseBlock != null) {
				current.setOwnedElse(buildBlock(ctx.elseBlock));
			}
		} else if (ctx.elseBlock != null) {
			ifExp.setOwnedElse(buildBlock(ctx.elseBlock));
		}
		return ifExp;
	}

	@Override
	public LetExp visitLetExp(QvtOParser.LetExpContext ctx) {
		List<QvtOParser.LetBindingContext> bindings = ctx.letBinding();
		QvtoEnvironment savedEnv = this.environment;

		LetExp outermost = null;
		LetExp current = null;

		for (QvtOParser.LetBindingContext bindCtx : bindings) {
			Variable var = OCL.createVariable();
			var.setName(qvtoIdentifierText(bindCtx.qvtoIdentifier()));
			if (bindCtx.typeExpression() != null) {
				var.setType(resolveTypeExpression(bindCtx.typeExpression()));
			}
			var.setOwnedInit((OclExpression) visit(bindCtx.expression()));

			this.environment = this.environment.nested(var);

			LetExp letExp = OCL.createLetExp();
			letExp.setOwnedVariable(var);

			if (outermost == null) {
				outermost = letExp;
			} else {
				current.setOwnedIn(letExp);
			}
			current = letExp;
		}

		current.setOwnedIn((OclExpression) visit(ctx.expression()));
		this.environment = savedEnv;
		return outermost;
	}

	// ==================== Primary Expression Delegates ====================

	@Override
	public OclExpression visitSelfExp(QvtOParser.SelfExpContext ctx) {
		return environment.lookup("self")
				.<OclExpression>map(this::createVariableExp)
				.orElseGet(() -> {
					Variable selfVar = OCL.createVariable();
					selfVar.setName("self");
					return createVariableExp(selfVar);
				});
	}

	@Override
	public OclExpression visitThisExp(QvtOParser.ThisExpContext ctx) {
		return environment.lookup("this")
				.<OclExpression>map(this::createVariableExp)
				.orElseGet(() -> {
					Variable thisVar = OCL.createVariable();
					thisVar.setName("this");
					return createVariableExp(thisVar);
				});
	}

	@Override
	public OclExpression visitParenExp(QvtOParser.ParenExpContext ctx) {
		return (OclExpression) visit(ctx.expression());
	}

	@Override
	public OclExpression visitPrimaryExp(QvtOParser.PrimaryExpContext ctx) {
		return (OclExpression) visit(ctx.primaryExpression());
	}

	@Override
	public OclExpression visitLiteralExp(QvtOParser.LiteralExpContext ctx) {
		return (OclExpression) visit(ctx.literalExpression());
	}

	@Override
	public TypeExp visitPrimitiveTypeExp(QvtOParser.PrimitiveTypeExpContext ctx) {
		TypeExp exp = OCL.createTypeExp();
		exp.setReferredType(createPrimitiveType(ctx.primitiveType().getText()));
		return exp;
	}

	@Override
	public TypeExp visitCollectionTypeExp(QvtOParser.CollectionTypeExpContext ctx) {
		TypeExp exp = OCL.createTypeExp();
		exp.setReferredType(resolveCollectionType(ctx.collectionType()));
		return exp;
	}

	@Override
	public TypeExp visitMapTypeExp(QvtOParser.MapTypeExpContext ctx) {
		TypeExp exp = OCL.createTypeExp();
		exp.setReferredType(resolveMapType(ctx.mapType()));
		return exp;
	}

	@Override
	public TypeExp visitTupleTypeExp(QvtOParser.TupleTypeExpContext ctx) {
		TypeExp exp = OCL.createTypeExp();
		exp.setReferredType(resolveTupleType(ctx.tupleType()));
		return exp;
	}

	@Override
	public OperationCallExp visitOperationCallExp(QvtOParser.OperationCallExpContext ctx) {
		List<String> segments = pathNameSegments(ctx.pathName());
		String opName = segments.get(segments.size() - 1);

		OperationCallExp exp = OCL.createOperationCallExp();
		exp.setIsImplicit(true);

		// Implicit source: self (if available)
		environment.lookup("self").ifPresent(selfVar -> {
			VariableExp selfRef = createVariableExp(selfVar);
			exp.setOwnedSource(selfRef);
		});

		if (ctx.argumentList() != null) {
			for (QvtOParser.ExpressionContext argCtx : ctx.argumentList().expression()) {
				exp.getOwnedArguments().add((OclExpression) visit(argCtx));
			}
		}

		resolveOperation(exp, opName);
		return exp;
	}

	// ==================== QVT-O Primary Delegates ====================

	@Override
	public OclExpression visitBlockPrimary(QvtOParser.BlockPrimaryContext ctx) {
		return (OclExpression) visit(ctx.blockExp());
	}

	@Override
	public OclExpression visitWhilePrimary(QvtOParser.WhilePrimaryContext ctx) {
		return (OclExpression) visit(ctx.whileExp());
	}

	@Override
	public OclExpression visitForPrimary(QvtOParser.ForPrimaryContext ctx) {
		return (OclExpression) visit(ctx.forExp());
	}

	@Override
	public OclExpression visitSwitchPrimary(QvtOParser.SwitchPrimaryContext ctx) {
		return (OclExpression) visit(ctx.switchExp());
	}

	@Override
	public OclExpression visitComputePrimary(QvtOParser.ComputePrimaryContext ctx) {
		return (OclExpression) visit(ctx.computeExp());
	}

	@Override
	public OclExpression visitObjectPrimary(QvtOParser.ObjectPrimaryContext ctx) {
		return (OclExpression) visit(ctx.objectExp());
	}

	@Override
	public OclExpression visitNewPrimary(QvtOParser.NewPrimaryContext ctx) {
		return (OclExpression) visit(ctx.newExp());
	}

	@Override
	public OclExpression visitMappingCallPrimary(QvtOParser.MappingCallPrimaryContext ctx) {
		return (OclExpression) visit(ctx.mappingCallExp());
	}

	@Override
	public OclExpression visitResolvePrimary(QvtOParser.ResolvePrimaryContext ctx) {
		return (OclExpression) visit(ctx.resolveExp());
	}

	@Override
	public OclExpression visitResolveInPrimary(QvtOParser.ResolveInPrimaryContext ctx) {
		return (OclExpression) visit(ctx.resolveInExp());
	}

	@Override
	public OclExpression visitTryPrimary(QvtOParser.TryPrimaryContext ctx) {
		return (OclExpression) visit(ctx.tryExp());
	}

	@Override
	public OclExpression visitRaisePrimary(QvtOParser.RaisePrimaryContext ctx) {
		return (OclExpression) visit(ctx.raiseExp());
	}

	@Override
	public OclExpression visitAssertPrimary(QvtOParser.AssertPrimaryContext ctx) {
		return (OclExpression) visit(ctx.assertExp());
	}

	@Override
	public OclExpression visitLogPrimary(QvtOParser.LogPrimaryContext ctx) {
		return (OclExpression) visit(ctx.logExp());
	}

	@Override
	public OclExpression visitReturnPrimary(QvtOParser.ReturnPrimaryContext ctx) {
		return (OclExpression) visit(ctx.returnExp());
	}

	@Override
	public OclExpression visitBreakPrimary(QvtOParser.BreakPrimaryContext ctx) {
		return IMP.createBreakExp();
	}

	@Override
	public OclExpression visitContinuePrimary(QvtOParser.ContinuePrimaryContext ctx) {
		return IMP.createContinueExp();
	}

	@Override
	public OclExpression visitVarDeclPrimary(QvtOParser.VarDeclPrimaryContext ctx) {
		return (OclExpression) visit(ctx.varDeclExp());
	}

	// ==================== Imperative Expressions ====================

	@Override
	public BlockExp visitBlockExp(QvtOParser.BlockExpContext ctx) {
		BlockExp block = IMP.createBlockExp();
		for (OclExpression stmtExpr : blockContents(ctx)) {
			block.getBody().add(stmtExpr);
		}
		return block;
	}

	@Override
	public WhileExp visitWhileBasic(QvtOParser.WhileBasicContext ctx) {
		WhileExp whileExp = IMP.createWhileExp();
		whileExp.setCondition((OclExpression) visit(ctx.expression()));
		whileExp.setBody(buildBlock(ctx.block()));
		return whileExp;
	}

	@Override
	public ComputeExp visitWhileWithInit(QvtOParser.WhileWithInitContext ctx) {
		// §8.2.2.4: while (x:Type := init; condition) { body }
		// Desugars to: compute (x:Type = init) { while (condition) { body } }
		QvtoEnvironment savedEnv = this.environment;

		Variable returnedElement = OCL.createVariable();
		returnedElement.setName(qvtoIdentifierText(ctx.varName));
		if (ctx.type != null) {
			returnedElement.setType(resolveTypeExpression(ctx.type));
		}
		returnedElement.setOwnedInit((OclExpression) visit(ctx.initValue));
		this.environment = this.environment.nested(returnedElement);

		WhileExp whileExp = IMP.createWhileExp();
		whileExp.setCondition((OclExpression) visit(ctx.condition));
		whileExp.setBody(buildBlock(ctx.block()));

		ComputeExp computeExp = IMP.createComputeExp();
		computeExp.setReturnedElement(returnedElement);
		computeExp.setBody(whileExp);

		this.environment = savedEnv;
		return computeExp;
	}

	/**
	 * §8.2.2.6: ForExp as arrow call — coll->forEach(x) { ... }
	 * Sets the source of the ForExp to the collection expression.
	 * If compute shorthand is used (forEach(i;x:X=init|cond)), wraps in ComputeExp.
	 */
	private OclExpression createForEachArrowCall(OclExpression source,
			QvtOParser.ForEachCallContext ctx) {
		ForExp forExp = IMP.createForExp();
		forExp.setName(ctx.forKind().getText());
		forExp.setOwnedSource(source);

		QvtoEnvironment savedEnv = this.environment;

		QvtOParser.ForVarListContext varList = ctx.forVarList();
		QvtOParser.IteratorVariablesContext iterVars = varList.iteratorVariables();

		// The compute variable is declared before the body that refers to it (#384)
		Variable computeVar = computeShorthandVariable(varList);
		if (computeVar != null) {
			this.environment = this.environment.nested(computeVar);
		}

		for (int i = 0; i < iterVars.qvtoIdentifier().size(); i++) {
			Variable iterVar = OCL.createVariable();
			iterVar.setName(qvtoIdentifierText(iterVars.qvtoIdentifier(i)));
			if (i < iterVars.typeExpression().size() && iterVars.typeExpression(i) != null) {
				iterVar.setType(resolveTypeExpression(iterVars.typeExpression(i)));
			}
			forExp.getOwnedIterators().add(iterVar);
			this.environment = this.environment.nested(iterVar);
		}

		if (ctx.expression() != null) {
			forExp.setCondition((OclExpression) visit(ctx.expression()));
		}

		forExp.setOwnedBody(buildBlock(ctx.block()));

		this.environment = savedEnv;

		// §8.2.2.6: compute shorthand — forEach(i;x:X=init|cond) ≡ compute(x:X=init) forEach(i|cond)
		return wrapInComputeIfShorthand(forExp, computeVar);
	}

	@Override
	public OclExpression visitForExp(QvtOParser.ForExpContext ctx) {
		ForExp forExp = IMP.createForExp();
		forExp.setName(ctx.forKind().getText());

		QvtoEnvironment savedEnv = this.environment;

		QvtOParser.ForVarListContext varList = ctx.forVarList();
		QvtOParser.IteratorVariablesContext iterVars = varList.iteratorVariables();

		// The compute variable is declared before the body that refers to it (#384)
		Variable computeVar = computeShorthandVariable(varList);
		if (computeVar != null) {
			this.environment = this.environment.nested(computeVar);
		}

		for (int i = 0; i < iterVars.qvtoIdentifier().size(); i++) {
			Variable iterVar = OCL.createVariable();
			iterVar.setName(qvtoIdentifierText(iterVars.qvtoIdentifier(i)));
			if (i < iterVars.typeExpression().size() && iterVars.typeExpression(i) != null) {
				iterVar.setType(resolveTypeExpression(iterVars.typeExpression(i)));
			}
			forExp.getOwnedIterators().add(iterVar);
			this.environment = this.environment.nested(iterVar);
		}

		// Condition after '|' if present (in forExp rule, not forVarList)
		if (ctx.expression() != null) {
			forExp.setCondition((OclExpression) visit(ctx.expression()));
		}

		forExp.setOwnedBody(buildBlock(ctx.block()));

		this.environment = savedEnv;

		// §8.2.2.6: compute shorthand — forEach(i;x:X=init|cond) ≡ compute(x:X=init) forEach(i|cond)
		return wrapInComputeIfShorthand(forExp, computeVar);
	}

	/**
	 * §8.2.2.6: the variable of a compute shorthand ({@code name:Type=init} after ';'), or
	 * {@code null} when the forVarList has none. Its init is built in the scope around the loop.
	 */
	private Variable computeShorthandVariable(QvtOParser.ForVarListContext varList) {
		// Compute shorthand: forVarList matched alternative 1 (i;x:Type=init)
		// Detected by qvtoIdentifier being present (the compute variable name)
		if (varList.qvtoIdentifier() == null) {
			return null;
		}
		Variable computeVar = OCL.createVariable();
		computeVar.setName(qvtoIdentifierText(varList.qvtoIdentifier()));
		if (varList.typeExpression() != null) {
			computeVar.setType(resolveTypeExpression(varList.typeExpression()));
		}
		if (varList.expression() != null) {
			computeVar.setOwnedInit((OclExpression) visit(varList.expression()));
		}
		return computeVar;
	}

	/**
	 * §8.2.2.6: wraps the ForExp in a ComputeExp when it has a compute shorthand variable.
	 * Otherwise returns the ForExp unchanged.
	 */
	private OclExpression wrapInComputeIfShorthand(ForExp forExp, Variable computeVar) {
		if (computeVar == null) {
			return forExp;
		}
		ComputeExp computeExp = IMP.createComputeExp();
		computeExp.setReturnedElement(computeVar);
		computeExp.setBody(forExp);
		return computeExp;
	}

	@Override
	public OclExpression visitSwitchExp(QvtOParser.SwitchExpContext ctx) {
		return buildSwitchExp(ctx, ctx.switchIterator());
	}

	/**
	 * Builds a switch. The arrow form {@code coll->switch(x) {…}} has bound its iterator already
	 * and passes {@code null}, so the cases refer to that iterator, not to a second variable of
	 * the same name (#384).
	 */
	private OclExpression buildSwitchExp(QvtOParser.SwitchExpContext ctx,
			QvtOParser.SwitchIteratorContext iterCtx) {
		// §8.4.7: switch ('(' <iter_declarator> ')')? <switch_body>

		QvtoEnvironment savedEnv = null;
		VariableInitExp varInitExp = null;

		if (iterCtx != null) {
			// Standalone switch with iterator: switch (x := expr) { ... }
			// Bind iterator variable in scope so case conditions can reference it.
			String varName = qvtoIdentifierText(iterCtx.qvtoIdentifier());
			Variable iterVar = OCL.createVariable();
			iterVar.setName(varName);
			if (iterCtx.typeExpression() != null) {
				EClassifier varType = resolveTypeExpression(iterCtx.typeExpression());
				if (varType != null) {
					iterVar.setType(varType);
				}
			}

			if (iterCtx.expression() != null) {
				// Has init expression: wrap in BlockExp { var x := expr; switch { ... } }
				Variable initVar = OCL.createVariable();
				initVar.setName(varName);
				if (iterVar.getType() != null) {
					initVar.setType(iterVar.getType());
				}
				initVar.setOwnedInit((OclExpression) visit(iterCtx.expression()));
				varInitExp = IMP.createVariableInitExp();
				varInitExp.setReferredVariable(initVar);
				varInitExp.setWithResult(true); // ::= semantics — block returns switch result, not void
				// The cases refer to the variable the block declares, not to a second one (#384)
				iterVar = initVar;
			}

			savedEnv = this.environment;
			this.environment = this.environment.nested(iterVar);
		}

		SwitchExp switchExp = IMP.createSwitchExp();

		for (QvtOParser.SwitchAltContext altCtx : ctx.switchAlt()) {
			AltExp alt = IMP.createAltExp();
			alt.setCondition((OclExpression) visit(altCtx.expression(0)));
			alt.setBody((OclExpression) visit(altCtx.expression(1)));
			switchExp.getAlternativePart().add(alt);
		}

		// else part
		if (ctx.expression() != null) {
			switchExp.setElsePart((OclExpression) visit(ctx.expression()));
		}

		if (savedEnv != null) {
			this.environment = savedEnv;
		}

		// If there's an iterator with init, wrap: let x = expr in switch { ... } — a block would
		// answer null (§8.2.2.2), the let answers the switch (#339)
		if (varInitExp != null) {
			LetExp letExp = OCL.createLetExp();
			letExp.setOwnedVariable(varInitExp.getReferredVariable());
			letExp.setOwnedIn(switchExp);
			return letExp;
		}

		return switchExp;
	}

	@Override
	public ComputeExp visitComputeExp(QvtOParser.ComputeExpContext ctx) {
		ComputeExp computeExp = IMP.createComputeExp();

		QvtoEnvironment savedEnv = this.environment;

		Variable returnedElement = buildVarFromDeclarator(ctx.varDeclarator());
		computeExp.setReturnedElement(returnedElement);
		this.environment = this.environment.nested(returnedElement);

		computeExp.setBody(buildBlock(ctx.block()));

		this.environment = savedEnv;
		return computeExp;
	}

	@Override
	public ObjectExp visitObjectExp(QvtOParser.ObjectExpContext ctx) {
		ObjectExp objectExp = QVTO.createObjectExp();

		// optional variable name: object (varName :) Type { ... } — a variable already in scope is
		// the one the object expression refers to (§8.2.2.24), not a second one of its name (#384)
		Variable existing = ctx.varName != null
				? this.environment.lookup(qvtoIdentifierText(ctx.varName)).orElse(null)
				: null;
		Variable refVar = existing != null ? existing : OCL.createVariable();
		if (existing == null) {
			// Anonymous object expression: use an internal name so the enclosing
			// operation's 'result' is not shadowed inside the body (§8.2.1.24, #413)
			refVar.setName(ctx.varName != null ? qvtoIdentifierText(ctx.varName) : "_objectExp");
		}
		objectExp.setReferredObject(refVar);

		// Type → instantiatedClass (if resolvable as EClass)
		if (ctx.typeExpression() != null) {
			EClassifier type = resolveTypeExpression(ctx.typeExpression());
			if (type instanceof EClass ec) {
				objectExp.setInstantiatedClass(ec);
				objectExp.setType(type);
				if (existing == null) {
					refVar.setType(type);
				}
			}
		}

		// §8.1.6: @extentName → explicit extent routing
		if (ctx.extentName != null) {
			Variable extentVar = OCL.createVariable();
			extentVar.setName(qvtoIdentifierText(ctx.extentName));
			objectExp.setExtent(extentVar);
		}

		QvtoEnvironment savedEnv = this.environment;
		this.environment = this.environment.nestedObjectBody(refVar);

		// Body as ConstructorBody
		var body = QVTO.createConstructorBody();
		for (OclExpression stmtExpr : blockContents(ctx.block())) {
			body.getContent().add(stmtExpr);
		}
		objectExp.setBody(body);

		this.environment = savedEnv;
		return objectExp;
	}

	@Override
	public InstantiationExp visitNewExp(QvtOParser.NewExpContext ctx) {
		return buildInstantiation(ctx.newTail());
	}

	/** {@code new T@extent(args)}: a class instantiation, or of an imported transformation. */
	private InstantiationExp buildInstantiation(QvtOParser.NewTailContext ctx) {
		List<String> segments = pathNameSegments(ctx.pathName());
		String typeName = String.join("::", segments);

		// §8.1.13: Check if the type name refers to an imported transformation
		Module importedStub = importedModuleStubs.get(typeName);
		if (importedStub != null) {
			TransformationInstantiationExp exp = IMP.createTransformationInstantiationExp();
			// Set the stub as instantiated class (linker will resolve the real module)
			if (importedStub instanceof OperationalTransformation ot) {
				exp.setImportedTransformation(ot);
			}
			// instantiatedClass is set to a placeholder EClass (the stub's module class)
			// The linker will replace the stub, and the evaluator will use importedTransformation
			if (ctx.argumentList() != null) {
				for (QvtOParser.ExpressionContext argCtx : ctx.argumentList().expression()) {
					exp.getArgument().add((OclExpression) visit(argCtx));
				}
			}
			return exp;
		}

		// Regular class instantiation
		InstantiationExp exp = IMP.createInstantiationExp();
		EClassifier classifier = resolveClassifier(segments);
		if (classifier instanceof EClass ec) {
			exp.setInstantiatedClass(ec);
		}

		// §8.1.3: @extentName → explicit extent routing
		if (ctx.extentName != null) {
			Variable extentVar = OCL.createVariable();
			extentVar.setName(qvtoIdentifierText(ctx.extentName));
			exp.setExtent(extentVar);
		}

		if (ctx.argumentList() != null) {
			for (QvtOParser.ExpressionContext argCtx : ctx.argumentList().expression()) {
				exp.getArgument().add((OclExpression) visit(argCtx));
			}
		}

		return exp;
	}

	@Override
	public MappingCallExp visitMappingCallExp(QvtOParser.MappingCallExpContext ctx) {
		MappingCallExp exp = QVTO.createMappingCallExp();
		exp.setIsStrict("xmap".equals(ctx.mappingCallKind().getText()));

		exp.setName(mappingName(ctx.scopedName()));

		if (ctx.argumentList() != null) {
			for (QvtOParser.ExpressionContext argCtx : ctx.argumentList().expression()) {
				exp.getOwnedArguments().add((OclExpression) visit(argCtx));
			}
		}

		return exp;
	}

	@Override
	public ResolveExp visitResolveExp(QvtOParser.ResolveExpContext ctx) {
		ResolveExp exp = QVTO.createResolveExp();

		String kind = ctx.resolveKind().getText();
		exp.setIsDeferred(ctx.getChild(0).getText().equals("late"));
		exp.setIsInverse(kind.startsWith("inv"));
		exp.setOne(kind.contains("one"));

		if (ctx.resolveArgs() != null) {
			buildResolveArgs(exp, ctx.resolveArgs());
		}

		return exp;
	}

	@Override
	public ResolveInExp visitResolveInExp(QvtOParser.ResolveInExpContext ctx) {
		ResolveInExp exp = QVTO.createResolveInExp();

		String kind = ctx.resolveInKind().getText();
		exp.setIsDeferred(ctx.getChild(0).getText().equals("late"));
		exp.setIsInverse(kind.startsWith("inv"));
		exp.setOne(kind.contains("one"));

		// §8.1.11.4: Resolve the scoped mapping name to a MappingOperation reference
		exp.setInMapping(resolveInMapping(ctx.scopedName()));

		if (ctx.resolveArgs() != null) {
			buildResolveArgs(exp, ctx.resolveArgs());
		}

		return exp;
	}

	@Override
	public TryExp visitTryExp(QvtOParser.TryExpContext ctx) {
		TryExp tryExp = IMP.createTryExp();

		// Try body
		for (OclExpression stmtExpr : blockContents(ctx.block())) {
			tryExp.getTryBody().add(stmtExpr);
		}

		// Catch clauses
		for (QvtOParser.CatchClauseContext catchCtx : ctx.catchClause()) {
			CatchExp catchExp = IMP.createCatchExp();

			if (catchCtx.exceptionTypeList() != null) {
				for (QvtOParser.PathNameContext pathCtx : catchCtx.exceptionTypeList().pathName()) {
					List<String> segments = pathNameSegments(pathCtx);
					EClassifier exType = resolveClassifier(segments);
					if (exType != null) {
						catchExp.getException().add(exType);
					}
				}
			}

			// §8.2.2.14 exceptionVariable: "the variable through which the caught exception may be
			// accessed" — typed by the listed exception, the common supertype of several, or
			// Exception (#340)
			QvtoEnvironment savedEnv = this.environment;
			if (catchCtx.exceptionVar != null) {
				Variable exceptionVariable = OCL.createVariable();
				exceptionVariable.setName(qvtoIdentifierText(catchCtx.exceptionVar));
				exceptionVariable.setType(commonExceptionType(catchExp.getException()));
				catchExp.setExceptionVariable(exceptionVariable);
				this.environment = this.environment.nested(exceptionVariable);
			}
			try {
				for (OclExpression stmtExpr : blockContents(catchCtx.block())) {
					catchExp.getBody().add(stmtExpr);
				}
			} finally {
				this.environment = savedEnv;
			}

			tryExp.getExceptClause().add(catchExp);
		}

		return tryExp;
	}

	/** The most derived class the listed exceptions share, Exception if they share none or none is listed. */
	private static EClassifier commonExceptionType(List<EClassifier> exceptions) {
		EClassifier base = QvtoStandardLibraryTypes.lookup("Exception");
		if (exceptions.size() == 1) {
			return exceptions.get(0);
		}
		if (exceptions.isEmpty() || !(exceptions.get(0) instanceof EClass first)) {
			return base;
		}
		List<EClass> candidates = new ArrayList<>();
		candidates.add(first);
		candidates.addAll(first.getEAllSuperTypes().reversed());
		for (EClass candidate : candidates) {
			if (exceptions.stream().allMatch(e -> e instanceof EClass c && (c == candidate || c.getEAllSuperTypes().contains(candidate)))) {
				return candidate;
			}
		}
		return base;
	}

	@Override
	public RaiseExp visitRaiseExp(QvtOParser.RaiseExpContext ctx) {
		RaiseExp raiseExp = IMP.createRaiseExp();

		if (ctx.pathName() != null) {
			List<String> segments = pathNameSegments(ctx.pathName());
			EClassifier exType = resolveClassifier(segments);
			if (exType != null) {
				raiseExp.setException(exType);
			}
			if (ctx.expression() != null) {
				raiseExp.setArgument((OclExpression) visit(ctx.expression()));
			}
		} else {
			// §8.2.2.15: raise "ProblemHere" is "a shorthand for raising a StringException with the
			// string as the constructor argument" — a StringException, so except (StringException)
			// catches it; it was an untyped Exception before (#340)
			StringLiteralExp msgExp = OCL.createStringLiteralExp();
			String text = ctx.STRING_LITERAL() != null ? ctx.STRING_LITERAL().getText()
					: ctx.DOUBLE_QUOTED_STRING().getText();
			msgExp.setStringSymbol(unescapeString(text.substring(1, text.length() - 1)));
			raiseExp.setArgument(msgExp);
			raiseExp.setException(QvtoStandardLibraryTypes.lookup("StringException"));
		}

		return raiseExp;
	}

	@Override
	public AssertExp visitAssertExp(QvtOParser.AssertExpContext ctx) {
		AssertExp assertExp = IMP.createAssertExp();

		// Optional severity identifier
		if (ctx.qvtoIdentifier() != null) {
			String severity = qvtoIdentifierText(ctx.qvtoIdentifier());
			assertExp.setSeverity(switch (severity) {
				case "warning" -> SeverityKind.WARNING;
				case "fatal" -> SeverityKind.FATAL;
				default -> SeverityKind.ERROR;
			});
		}

		assertExp.setAssertion((OclExpression) visit(ctx.expression()));

		if (ctx.logCallExp() != null) {
			assertExp.setLog(buildLogExp(ctx.logCallExp()));
		}

		return assertExp;
	}

	@Override
	public LogExp visitLogExp(QvtOParser.LogExpContext ctx) {
		LogExp logExp = IMP.createLogExp();
		logExp.setName("log");

		if (ctx.argumentList() != null) {
			for (QvtOParser.ExpressionContext argCtx : ctx.argumentList().expression()) {
				logExp.getOwnedArguments().add((OclExpression) visit(argCtx));
			}
		}

		if (ctx.expression() != null) {
			logExp.setCondition((OclExpression) visit(ctx.expression()));
		}

		return logExp;
	}

	@Override
	public ReturnExp visitReturnExp(QvtOParser.ReturnExpContext ctx) {
		ReturnExp returnExp = IMP.createReturnExp();
		if (ctx.expression() != null) {
			returnExp.setValue((OclExpression) visit(ctx.expression()));
		}
		return returnExp;
	}

	@Override
	public OclExpression visitVarDeclExp(QvtOParser.VarDeclExpContext ctx) {
		List<QvtOParser.VarDeclaratorContext> declarators = ctx.varDeclarator();
		if (declarators.size() == 1) {
			return buildVariableInitExp(declarators.get(0));
		}
		// §8.2.2.10: Multiple variable declarations grouped with unique var keyword
		BlockExp block = IMP.createBlockExp();
		for (QvtOParser.VarDeclaratorContext decl : declarators) {
			block.getBody().add(buildVariableInitExp(decl));
		}
		return block;
	}

	// ==================== Statement Building ====================

	/**
	 * Builds an expression from a statement context (assignment or expression statement).
	 * <p>
	 * When the grammar parses {@code var x := expr;} as an AssignStatement
	 * (because {@code :=} and {@code ::=} are assignOp tokens), this method
	 * detects the VariableInitExp on the left side and combines it into a
	 * variable declaration with init rather than producing an AssignExp.
	 */
	OclExpression buildStatement(QvtOParser.StatementContext ctx) {
		OclExpression built = null;
		if (ctx instanceof QvtOParser.VarDeclStatementContext varDeclCtx) {
			built = visitVarDeclExp(varDeclCtx.varDeclExp());
		} else if (ctx instanceof QvtOParser.ExpressionStatementContext exprCtx) {
			built = (OclExpression) visit(exprCtx.expression());
		}
		// A statement is reached by a direct call from the unit builder rather than through
		// visit(ParseTree), so this is where its position has to be recorded (#116).
		if (built != null && ctx.getStart() != null) {
			nodePositions.putIfAbsent(built, new SourcePosition(ctx.getStart().getLine(),
					ctx.getStart().getCharPositionInLine()));
			support.recordNode(built, ctx);
			// typed here for the same reason: a declaration does not pass through visit (#378)
			positionAt(ctx.getStart().getLine(), ctx.getStart().getCharPositionInLine());
			typeImperative(built);
		}
		return built;
	}

	private AssignExp buildAssignment(OclExpression left, OclExpression right, String op,
			OclExpression defaultValue) {
		AssignExp assign = IMP.createAssignExp();
		assign.setLeft(left);
		assign.getValue().add(right);
		assign.setIsReset(":=".equals(op) || "::=".equals(op));
		assign.setIsSubtract("-=".equals(op));
		if (defaultValue != null) {
			assign.setDefaultValue(defaultValue);
		}
		return assign;
	}

	// ==================== Type Resolution ====================

	EClassifier resolveTypeExpression(QvtOParser.TypeExpressionContext ctx) {
		// Every "Unknown type" comes through here, from eight call sites that each hold the
		// context — the choke point where the position is worth setting (#110).
		if (ctx != null && ctx.getStart() != null) {
			positions.positionAt(ctx.getStart().getLine(), ctx.getStart().getCharPositionInLine());
		}
		if (ctx.primitiveType() != null) {
			return createPrimitiveType(ctx.primitiveType().getText());
		}
		if (ctx.collectionType() != null) {
			return resolveCollectionType(ctx.collectionType());
		}
		if (ctx.mapType() != null) {
			return resolveMapType(ctx.mapType());
		}
		if (ctx.tupleType() != null) {
			return resolveTupleType(ctx.tupleType());
		}
		if (ctx.listType() != null) {
			return resolveListType(ctx.listType());
		}
		if (ctx.dictType() != null) {
			return resolveDictType(ctx.dictType());
		}
		if (ctx.pathName() != null) {
			return resolveClassifier(pathNameSegments(ctx.pathName()));
		}
		return null;
	}

	private OclType createPrimitiveType(String name) {
		// One Integer for the whole language, from the standard library (#154)
		return OclStandardLibrary.INSTANCE.type(name).orElseGet(() -> {
			var type = OCL.createPrimitiveType();
			type.setName(name);
			return type;
		});
	}

	/** The packages the unit declared with modeltype — the scope of unqualified type names. */
	private final Set<EPackage> declaredPackages;

	private OclType resolveCollectionType(QvtOParser.CollectionTypeContext ctx) {
		CollectionKind kind = resolveCollectionKind(ctx.collectionKind().getText());
		EClassifier elementType = resolveTypeExpression(ctx.typeExpression());
		CollectionType type = switch (kind) {
			case SET -> OCL.createSetType();
			case ORDERED_SET -> OCL.createOrderedSetType();
			case BAG -> OCL.createBagType();
			case SEQUENCE -> OCL.createSequenceType();
			default -> OCL.createCollectionType();
		};
		type.setKind(kind);
		type.setElementType(elementType);
		return type;
	}

	private OclType resolveMapType(QvtOParser.MapTypeContext ctx) {
		MapType type = OCL.createMapType();
		type.setKeyType(resolveTypeExpression(ctx.typeExpression(0)));
		type.setValueType(resolveTypeExpression(ctx.typeExpression(1)));
		return type;
	}

	private OclType resolveTupleType(QvtOParser.TupleTypeContext ctx) {
		var type = OCL.createTupleType();
		for (QvtOParser.TupleTypePartContext partCtx : ctx.tupleTypePart()) {
			var part = OCL.createTuplePart();
			part.setName(qvtoIdentifierText(partCtx.qvtoIdentifier()));
			part.setType(resolveTypeExpression(partCtx.typeExpression()));
			type.getOwnedParts().add(part);
		}
		return type;
	}

	/** D26: List(T) → SequenceType(T) */
	private OclType resolveListType(QvtOParser.ListTypeContext ctx) {
		SequenceType type = OCL.createSequenceType();
		type.setKind(CollectionKind.SEQUENCE);
		type.setElementType(resolveTypeExpression(ctx.typeExpression()));
		return type;
	}

	/** D26: Dict(K, V) → MapType(K, V) */
	private OclType resolveDictType(QvtOParser.DictTypeContext ctx) {
		MapType type = OCL.createMapType();
		type.setKeyType(resolveTypeExpression(ctx.typeExpression(0)));
		type.setValueType(resolveTypeExpression(ctx.typeExpression(1)));
		return type;
	}

	// ==================== Name Resolution ====================

	/**
	 * Registers a module-local type name — a {@code typedef} — so that later
	 * references resolve to its base type instead of a fabricated placeholder.
	 *
	 * @param name the declared name
	 * @param type the classifier it stands for
	 */
	void registerLocalType(String name, EClassifier type) {
		if (name != null && type != null) {
			localTypes.put(name, type);
		}
	}

	EClassifier resolveClassifier(List<String> segments) {
		EClassifier found = findClassifier(segments);
		return found != null ? found : unresolvedName(String.join("::", segments));
	}

	/**
	 * A classifier named by a path, without reporting a miss. §7.5.7: every segment but the last
	 * names a package — by its name or its nsURI — each nested in the one before, and the last
	 * is the classifier. Only a root package used to be matched, so a type of a nested package
	 * was out of reach (#451). §8.2.1.6: the first segment may name a {@code modeltype} of the
	 * unit instead, which stands for its whole metamodel and is the only qualifier that tells two
	 * metamodels of one root package name apart (#442).
	 *
	 * @return the classifier, or {@code null} if the path names none in scope
	 */
	private EClassifier findClassifier(List<String> segments) {
		if (segments.size() == 1) {
			return findClassifier(segments.get(0));
		}
		List<String> path = segments.subList(0, segments.size() - 1);
		String classifierName = segments.get(segments.size() - 1);
		EClassifier ofModelType = firstNamed(packagesOfModelType(path), classifierName);
		EClassifier ofDeclared = firstNamed(declaredPackagesAlong(path), classifierName);
		if (ofModelType != null && ofDeclared != null && ofModelType != ofDeclared) {
			// §8.4.8.1: "If the resolution rule provides more than one result, the specification
			// is erroneous" — one reading is the unit's own model type, the other a package of
			// another metamodel it declared, and neither is the obvious one
			diagnostics.add(positions.at("'" + path.get(0) + "' is a model type and a package, and they"
					+ " disagree about '" + classifierName + "': " + qualified(ofModelType) + " and "
					+ qualified(ofDeclared) + "; rename the model type (§8.4.8.1)"));
		}
		if (ofModelType != null) {
			return ofModelType;
		}
		// Last, the registry: what the unit declared decides before what the JVM happens to
		// hold, as it does for an unqualified name (#158)
		return ofDeclared != null ? ofDeclared : firstNamed(registryPackagesAlong(path), classifierName);
	}

	/**
	 * The packages a path reaches when its first segment names a {@code modeltype}: that
	 * metamodel and the packages it contains, then a segment at a time among their subpackages.
	 */
	private List<EPackage> packagesOfModelType(List<String> path) {
		List<EPackage> declared = modelTypes.get(path.get(0));
		if (declared == null) {
			return List.of();
		}
		List<EPackage> reached = new ArrayList<>();
		for (EPackage metamodel : declared) {
			addWithSubpackages(metamodel, reached);
		}
		return descend(reached, path.subList(1, path.size()));
	}

	private static EClassifier firstNamed(List<EPackage> packages, String classifierName) {
		for (EPackage pkg : packages) {
			EClassifier found = pkg.getEClassifier(classifierName);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	/**
	 * The packages a path of package names reaches among what the unit declared: the first
	 * segment by name or nsURI, each further segment among the subpackages of what the segment
	 * before reached.
	 */
	private List<EPackage> declaredPackagesAlong(List<String> path) {
		List<EPackage> reached = new ArrayList<>();
		for (EPackage pkg : declaredScope()) {
			if (isNamed(pkg, path.get(0))) {
				reached.add(pkg);
			}
		}
		return descend(reached, path.subList(1, path.size()));
	}

	/** The same path among the packages of the registry, which the unit did not declare. */
	private List<EPackage> registryPackagesAlong(List<String> path) {
		if (packageRegistry == null) {
			return List.of();
		}
		List<EPackage> reached = new ArrayList<>();
		for (Object key : packageRegistry.keySet().toArray()) {
			EPackage pkg = packageRegistry.getEPackage((String) key);
			if (pkg != null && isNamed(pkg, path.get(0)) && !reached.contains(pkg)) {
				reached.add(pkg);
			}
		}
		return descend(reached, path.subList(1, path.size()));
	}

	/** The subpackages the remaining segments name, one segment at a time. */
	private static List<EPackage> descend(List<EPackage> reached, List<String> remaining) {
		for (String segment : remaining) {
			List<EPackage> nested = new ArrayList<>();
			for (EPackage pkg : reached) {
				for (EPackage sub : pkg.getESubpackages()) {
					if (isNamed(sub, segment)) {
						nested.add(sub);
					}
				}
			}
			reached = nested;
		}
		return reached;
	}

	private static boolean isNamed(EPackage pkg, String segment) {
		return segment.equals(pkg.getName()) || segment.equals(pkg.getNsURI());
	}

	/**
	 * A simple type name — a typedef, a class of a declared package, or a name of the QVT-O
	 * standard library — without reporting a miss.
	 *
	 * @return the classifier, or {@code null} if the name is no type in scope
	 */
	private EClassifier findClassifier(String name) {
		EClassifier local = localTypes.get(name);
		if (local != null) {
			return local;
		}
		// §8.2.1.6: "A model type is defined as a subclass of Class", and §8.1.21 declares a
		// variable with one — `var qvtSpec : QVT;`. The name of a model type is therefore a type
		// name, not only a qualifier of its metamodel's types.
		ModelType modelType = declaredModelTypes.get(name);
		EClassifier fromRegistry = findInDeclaredPackages(name);
		if (modelType != null) {
			if (fromRegistry != null) {
				// §8.4.8.1: "If the resolution rule provides more than one result, the
				// specification is erroneous"
				diagnostics.add(positions.at("'" + name + "' is a model type and a type of a"
						+ " declared metamodel (" + qualified(fromRegistry) + "); rename the"
						+ " model type (§8.4.8.1)"));
			}
			return modelType;
		}
		if (fromRegistry != null) {
			return fromRegistry;
		}
		// QVT v1.3 §8.3.1: names of the QVT-O standard library — Exception and its
		// subclasses, and the Void synonym — belong to the language, not to a
		// metamodel, so they resolve here rather than through the registry.
		return QvtoStandardLibraryTypes.lookup(name);
	}

	/**
	 * An Integer literal. It is held as an ELong; larger Integers are reached by arithmetic or
	 * toInteger(), which are unbounded (#322). A larger literal is a parse error, as in the OCL
	 * parser — it used to escape as Java's NumberFormatException (#344).
	 */
	private IntegerLiteralExp integerLiteral(String text, Token start) {
		IntegerLiteralExp exp = OCL.createIntegerLiteralExp();
		try {
			exp.setIntegerSymbol(Long.parseLong(text));
		} catch (NumberFormatException e) {
			positions.positionAt(start.getLine(), start.getCharPositionInLine());
			diagnostics.add(positions.at("Integer literal out of range (64 bit): " + text));
		}
		return exp;
	}

	/**
	 * Records a type name that resolved nowhere and returns the stand-in the rest of the visit
	 * uses in its place, so that it does not run into a {@code null} (#66).
	 *
	 * @param name the name as written
	 * @return the stand-in, one per name in this unit
	 */
	private EClassifier unresolvedName(String name) {
		EClassifier met = deferredType(name);
		if (met != null) {
			// One stand-in per name in a unit, so that two mentions of the same unknown type are
			// the same type — `var t : Tmp := object Tmp {}` conforms — and one binding at the
			// link answers both (#484).
			return met;
		}
		EClass placeholder = EcoreFactory.eINSTANCE.createEClass();
		placeholder.setName(name);
		EAnnotation mark = EcoreFactory.eINSTANCE.createEAnnotation();
		mark.setSource(QvtoUnitBuilder.DEFERRED_TYPE_ANNOTATION);
		placeholder.getEAnnotations().add(mark);
		// Not reported here: the name may be an intermediate class of a module this unit extends,
		// which is a stub while the unit parses and carries no classifiers yet. The unit decides
		// once it is complete, and defers to the link where it has a base (§8.2.1.4, #484).
		unresolvedTypes.add(new UnresolvedType(name, placeholder,
				positions.at("Unknown type (" + name + ")")));
		return placeholder;
	}

	/** The stand-in this unit already made for that name, if it made one (#484). */
	private EClassifier deferredType(String name) {
		for (UnresolvedType met : unresolvedTypes) {
			if (met.name().equals(name)) {
				return met.placeholder();
			}
		}
		return null;
	}

	/**
	 * A type name that resolved nowhere when the expression naming it was built.
	 *
	 * @param name the name as written
	 * @param placeholder what stands in its place until the name is known
	 * @param diagnostic what to report if it never is, at the name
	 */
	record UnresolvedType(String name, EClass placeholder, Resource.Diagnostic diagnostic) {}

	/**
	 * Returns the diagnostics collected while building expressions (#66).
	 */
	List<Resource.Diagnostic> getDiagnostics() {
		return diagnostics;
	}

	/**
	 * A classifier of that simple name in a package the unit declared with {@code modeltype}
	 * (QVT v1.3 §8.1.3). Not in every package the registry knows: until #158 that scan made
	 * a bare type name depend on what else was registered in the JVM.
	 */
	private EClassifier findInDeclaredPackages(String name) {
		EClassifier first = null;
		for (EPackage pkg : declaredScope()) {
			EClassifier found = pkg.getEClassifier(name);
			if (found == null || found == first) {
				continue;
			}
			if (first != null) {
				// §8.4.8.1: "If the resolution rule provides more than one result, the
				// specification is erroneous" — before, the first package won (#346)
				diagnostics.add(positions.at("Type '" + name + "' is ambiguous: " + qualified(first) + " and "
						+ qualified(found) + "; qualify it with its model type or package (§8.4.8.1)"));
				return first;
			}
			first = found;
		}
		return first;
	}

	private static String qualified(EClassifier classifier) {
		return classifier.getEPackage() != null ? classifier.getEPackage().getName() + "::" + classifier.getName()
				: classifier.getName();
	}

	/**
	 * The declared packages and the packages they contain: a modeltype's nsURI names the root
	 * of an Ecore tree, and a nested package's classifiers are part of that metamodel.
	 */
	private List<EPackage> declaredScope() {
		List<EPackage> scope = new ArrayList<>();
		for (EPackage declared : declaredPackages) {
			addWithSubpackages(declared, scope);
		}
		return scope;
	}

	private static void addWithSubpackages(EPackage ePackage, List<EPackage> scope) {
		if (scope.contains(ePackage)) {
			return;
		}
		scope.add(ePackage);
		for (EPackage nested : ePackage.getESubpackages()) {
			addWithSubpackages(nested, scope);
		}
	}

	private void resolveProperty(PropertyCallExp exp, String propName) {
		resolveProperty(exp, propName, null);
	}

	/**
	 * Resolves a property, falling back to the deprecated underscore prefix (§9.4.1, #430).
	 *
	 * @param exp the property call being built
	 * @param propName the name as written
	 * @param nameCtx where the name stands, for the deprecation warning; {@code null} reports at
	 *        the cursor
	 */
	private void resolveProperty(PropertyCallExp exp, String propName,
			QvtOParser.QvtoIdentifierContext nameCtx) {
		EClassifier sourceType = getSourceClassifier(exp.getOwnedSource());
		if (sourceType instanceof EClass eClass) {
			EStructuralFeature feature = eClass.getEStructuralFeature(propName);
			if (feature == null) {
				// §9.4.1: the name as written found nothing, so a leading underscore may be the
				// escape OCL 2.0 and 2.2 used. Second, so that a feature really called _post
				// keeps _post.
				feature = AbstractExpressionBuilder.deprecatedUnderscoreLookup(eClass, propName);
				if (feature != null) {
					warnDeprecatedEscape(propName, feature.getName(), nameCtx);
				}
			}
			if (feature != null) {
				exp.setReferredProperty(feature);
				EClassifier featureType = feature.getEType();
				if (featureType != null) {
					if (feature.isMany()) {
						exp.setType(createCollectionTypeForFeature(feature));
					} else {
						exp.setType(featureType);
					}
				}
				return;
			}
		}
		if (sourceType instanceof EClass eClass) {
			// Not reported here: an intermediate property and an opposite are added to the unit
			// after the expressions that read them were built. The unit checks these once it is
			// complete — see QvtoUnitBuilder#reportUnknownProperties (#430).
			unknownProperties.add(new UnknownProperty(eClass, propName,
					nameCtx != null ? nameCtx.getStart().getLine() : 0,
					nameCtx != null ? nameCtx.getStart().getCharPositionInLine() : 0));
		}
		EAttribute synth = EcoreFactory.eINSTANCE.createEAttribute();
		synth.setName(propName);
		exp.setReferredProperty(synth);
	}

	/**
	 * A property no class of the unit declared when the expression reading it was built.
	 *
	 * @param owner the type the name was looked up in
	 * @param name the property name as written
	 * @param line 1-based line of the name
	 * @param column 0-based column of the name
	 */
	record UnknownProperty(EClass owner, String name, int line, int column) {}

	/** The warning §9.3 asks for, at the name rather than at the enclosing expression. */
	private void warnDeprecatedEscape(String written, String resolved,
			QvtOParser.QvtoIdentifierContext nameCtx) {
		String message = AbstractExpressionBuilder.deprecatedEscapeMessage(written, resolved);
		warnings.add(nameCtx != null
				? new ParseDiagnostic(message, nameCtx.getStart().getLine(),
						nameCtx.getStart().getCharPositionInLine())
				: positions.at(message));
	}

	/**
	 * The operations of the QVT-O standard library that take a type: §8.3.4.6 to §8.3.4.9
	 * {@code Element::…subobjectsOf…(type : Classifier)} and §8.3.5.2/§8.3.5.3
	 * {@code Model::objectsOf…(type : Classifier)}. OCL's own are the parser's (#509).
	 */
	private static final Set<String> TYPE_ARGUMENT_OPERATIONS = Set.of(
			"objectsOfType", "objectsOfKind", "subobjectsOfType", "subobjectsOfKind",
			"allSubobjectsOfType", "allSubobjectsOfKind");

	private void resolveOperation(OperationCallExp exp, String opName) {
		// resolved and typed by the shared rules: a metamodel operation by its declaration, a
		// library operation by its signature (#378)
		support.resolveOperation(exp, opName);
	}

	private EClassifier getSourceClassifier(OclExpression source) {
		if (source == null) {
			return null;
		}
		EClassifier type = source.getType();
		if (type instanceof CollectionType colType) {
			return colType.getElementType();
		}
		return type;
	}

	private EClassifier inferElementType(OclExpression source) {
		if (source == null) {
			return null;
		}
		EClassifier type = source.getType();
		if (type instanceof CollectionType colType && colType.getElementType() != null) {
			return copyType(colType.getElementType());
		}
		return type;
	}

	// ==================== Internal Helpers ====================

	private OperationCallExp createUnaryOperation(String opName, OclExpression operand) {
		OperationCallExp exp = OCL.createOperationCallExp();
		exp.setOwnedSource(operand);
		resolveOperation(exp, opName);
		return exp;
	}

	private OperationCallExp createBinaryOperation(String opName, OclExpression left,
			OclExpression right) {
		OperationCallExp exp = OCL.createOperationCallExp();
		exp.setOwnedSource(left);
		exp.getOwnedArguments().add(right);
		resolveOperation(exp, opName);
		return exp;
	}

	private PropertyCallExp createPropertyCall(OclExpression source,
			QvtOParser.PropertySuffixContext ctx, boolean isSafe) {
		PropertyCallExp exp = OCL.createPropertyCallExp();
		exp.setOwnedSource(source);
		exp.setIsSafe(isSafe);
		exp.setIsPre(ctx.isMarkedPre() != null);

		String propName = qvtoIdentifierText(ctx.qvtoIdentifier());
		resolveProperty(exp, propName, ctx.qvtoIdentifier());
		return exp;
	}

	private OperationCallExp createDotOperationCall(OclExpression source,
			QvtOParser.DotCallSuffixContext ctx, boolean isSafe) {
		OperationCallExp exp = OCL.createOperationCallExp();
		exp.setOwnedSource(source);
		exp.setIsSafe(isSafe);
		exp.setIsPre(ctx.isMarkedPre() != null);

		if (ctx.argumentList() != null) {
			for (QvtOParser.ExpressionContext argCtx : ctx.argumentList().expression()) {
				exp.getOwnedArguments().add((OclExpression) visit(argCtx));
			}
		}

		String opName = qvtoIdentifierText(ctx.qvtoIdentifier());
		resolveOperation(exp, DEPRECATED_SYNONYMS.getOrDefault(opName, opName));
		return exp;
	}

	/**
	 * §8.3.2: the deprecated synonyms an implementation "may support" — cheap to support, and
	 * scripts written for older QVT tools use them (#345).
	 */
	private static final Map<String, String> DEPRECATED_SYNONYMS = Map.of(
			"isKindOf", "oclIsKindOf", "isTypeOf", "oclIsTypeOf", "asType", "oclAsType");

	private ResolveExp createDotResolveCall(OclExpression source,
			QvtOParser.ResolveCallSuffixContext ctx) {
		ResolveExp exp = QVTO.createResolveExp();
		exp.setOwnedSource(source);

		String kind = ctx.resolveKind().getText();
		exp.setIsDeferred(ctx.getStart().getText().equals("late"));
		exp.setIsInverse(kind.startsWith("inv"));
		exp.setOne(kind.contains("one"));

		if (ctx.resolveArgs() != null) {
			buildResolveArgs(exp, ctx.resolveArgs());
		}

		return exp;
	}

	private ResolveInExp createDotResolveInCall(OclExpression source,
			QvtOParser.ResolveInCallSuffixContext ctx) {
		ResolveInExp exp = QVTO.createResolveInExp();
		exp.setOwnedSource(source);

		String kind = ctx.resolveInKind().getText();
		exp.setIsDeferred(ctx.getStart().getText().equals("late"));
		exp.setIsInverse(kind.startsWith("inv"));
		exp.setOne(kind.contains("one"));

		// §8.1.11.4: Resolve the scoped mapping name to a MappingOperation reference
		exp.setInMapping(resolveInMapping(ctx.scopedName()));

		if (ctx.resolveArgs() != null) {
			buildResolveArgs(exp, ctx.resolveArgs());
		}

		return exp;
	}

	// §8.1.11.7: coll->late resolve(Type) = coll->xcollect(late resolve(Type))
	// Build ResolveExp with collection source — engine handles per-element iteration
	private ResolveExp createArrowResolveCall(OclExpression source,
			QvtOParser.ArrowResolveCallContext ctx) {
		ResolveExp exp = QVTO.createResolveExp();
		exp.setOwnedSource(source);
		String kind = ctx.resolveKind().getText();
		exp.setIsDeferred(ctx.getStart().getText().equals("late"));
		exp.setIsInverse(kind.startsWith("inv"));
		exp.setOne(kind.contains("one"));
		if (ctx.resolveArgs() != null) {
			buildResolveArgs(exp, ctx.resolveArgs());
		}
		return exp;
	}

	// §8.1.11.7: coll->late resolveIn(Mapping, Type) = coll->xcollect(late resolveIn(Mapping, Type))
	private ResolveInExp createArrowResolveInCall(OclExpression source,
			QvtOParser.ArrowResolveInCallContext ctx) {
		ResolveInExp exp = QVTO.createResolveInExp();
		exp.setOwnedSource(source);
		String kind = ctx.resolveInKind().getText();
		exp.setIsDeferred(ctx.getStart().getText().equals("late"));
		exp.setIsInverse(kind.startsWith("inv"));
		exp.setOne(kind.contains("one"));
		exp.setInMapping(resolveInMapping(ctx.scopedName()));
		if (ctx.resolveArgs() != null) {
			buildResolveArgs(exp, ctx.resolveArgs());
		}
		return exp;
	}

	private MappingCallExp createDotMappingCall(OclExpression source,
			QvtOParser.MappingCallSuffixContext ctx, boolean isSafe) {
		MappingCallExp exp = QVTO.createMappingCallExp();
		exp.setOwnedSource(source);
		exp.setIsSafe(isSafe);
		exp.setIsStrict("xmap".equals(ctx.mappingCallKind().getText()));

		exp.setName(mappingName(ctx.scopedName()));

		if (ctx.argumentList() != null) {
			for (QvtOParser.ExpressionContext argCtx : ctx.argumentList().expression()) {
				exp.getOwnedArguments().add((OclExpression) visit(argCtx));
			}
		}

		return exp;
	}

	private OclExpression createXcollectPropertyCall(OclExpression source,
			QvtOParser.ArrowPropertyCallContext propCtx) {
		// §8.2.2.7: "list->prop; // same as list->xcollect(i | i.prop)" — and xcollect collects
		// no null. Built as OCL's collect, which yields the same kind (Bag or Sequence), without
		// the null elements: a property read needs no loop of its own (#341)
		IteratorExp collectExp = OCL.createIteratorExp();
		collectExp.setOwnedSource(source);
		collectExp.setName("collect");

		Variable iterVar = OCL.createVariable();
		iterVar.setName("_xcol_it");
		EClassifier elementType = inferElementType(source);
		if (elementType != null) {
			iterVar.setType(elementType);
		}
		collectExp.getOwnedIterators().add(iterVar);

		// Build body: i.prop
		VariableExp iterRef = OCL.createVariableExp();
		iterRef.setReferredVariable(iterVar);
		PropertyCallExp propAccess = OCL.createPropertyCallExp();
		propAccess.setOwnedSource(iterRef);
		String propName = qvtoIdentifierText(propCtx.qvtoIdentifier());
		resolveProperty(propAccess, propName, propCtx.qvtoIdentifier());
		collectExp.setOwnedBody(propAccess);

		return withoutNulls(collectExp);
	}

	/** {@code collection->excluding(null)}: what xcollect leaves out of its result. */
	private OclExpression withoutNulls(OclExpression collection) {
		OperationCallExp excluding = OCL.createOperationCallExp();
		excluding.setName("excluding");
		excluding.setOwnedSource(collection);
		excluding.getOwnedArguments().add(OCL.createNullLiteralExp());
		return excluding;
	}

	/** An {@code xcollect} over the source with the given iterator (§8.2.2.7). */
	private static ImperativeIterateExp xcollect(OclExpression source, Variable iterVar) {
		ImperativeIterateExp xcollectExp = IMP.createImperativeIterateExp();
		xcollectExp.setOwnedSource(source);
		xcollectExp.setName("xcollect");
		xcollectExp.getOwnedIterators().add(iterVar);
		return xcollectExp;
	}

	/** The iterator a declarator {@code (a)} or {@code (a : T)} names, typed by the source if untyped. */
	private Variable arrowIterator(QvtOParser.ArrowIteratorContext ctx, OclExpression source) {
		Variable iterVar = OCL.createVariable();
		iterVar.setName(qvtoIdentifierText(ctx.qvtoIdentifier()));
		EClassifier type = ctx.typeExpression() != null ? resolveTypeExpression(ctx.typeExpression())
				: inferElementType(source);
		if (type != null) {
			iterVar.setType(type);
		}
		return iterVar;
	}

	private ImperativeIterateExp createArrowMappingIteratorCall(OclExpression source,
			QvtOParser.ArrowMappingIteratorCallContext ctx) {
		Variable iterVar = arrowIterator(ctx.arrowIterator(), source);
		ImperativeIterateExp xcollectExp = xcollect(source, iterVar);
		QvtoEnvironment savedEnv = this.environment;
		this.environment = this.environment.nested(iterVar);
		try {
			MappingCallExp mapCall = QVTO.createMappingCallExp();
			mapCall.setIsStrict("xmap".equals(ctx.mappingCallKind().getText()));
			mapCall.setName(mappingName(ctx.scopedName()));
			String sourceName = qvtoIdentifierText(ctx.callSource);
			mapCall.setOwnedSource(sourceName.equals(iterVar.getName()) ? createVariableExp(iterVar)
					: (OclExpression) visit(ctx.callSource));
			if (ctx.argumentList() != null) {
				for (QvtOParser.ExpressionContext argCtx : ctx.argumentList().expression()) {
					mapCall.getOwnedArguments().add((OclExpression) visit(argCtx));
				}
			}
			xcollectExp.setOwnedBody(mapCall);
		} finally {
			this.environment = savedEnv;
		}
		return xcollectExp;
	}

	private ImperativeIterateExp createArrowNewCall(OclExpression source, QvtOParser.ArrowNewCallContext ctx) {
		Variable iterVar = arrowIterator(ctx.arrowIterator(), source);
		ImperativeIterateExp xcollectExp = xcollect(source, iterVar);
		QvtoEnvironment savedEnv = this.environment;
		this.environment = this.environment.nested(iterVar);
		try {
			xcollectExp.setOwnedBody(buildInstantiation(ctx.newTail()));
		} finally {
			this.environment = savedEnv;
		}
		return xcollectExp;
	}

	private ImperativeIterateExp createArrowMappingCallOnCollection(OclExpression source,
			QvtOParser.ArrowMappingCallContext mapCtx) {
		// §8.2.2.7: list->map f() desugars to list->xcollect(i | i.map f()) — an xcollect, which
		// leaves the nulls of failed guards out; it was OCL's collect before #341
		Variable iterVar = OCL.createVariable();
		iterVar.setName("_xmap_it");
		EClassifier elementType = inferElementType(source);
		if (elementType != null) {
			iterVar.setType(elementType);
		}
		ImperativeIterateExp collectExp = xcollect(source, iterVar);

		// Build body: i.map f(args)
		VariableExp iterRef = OCL.createVariableExp();
		iterRef.setReferredVariable(iterVar);
		MappingCallExp mapCall = QVTO.createMappingCallExp();
		mapCall.setOwnedSource(iterRef);
		mapCall.setIsStrict("xmap".equals(mapCtx.mappingCallKind().getText()));
		mapCall.setName(mappingName(mapCtx.scopedName()));
		if (mapCtx.argumentList() != null) {
			for (QvtOParser.ExpressionContext argCtx : mapCtx.argumentList().expression()) {
				mapCall.getOwnedArguments().add((OclExpression) visit(argCtx));
			}
		}
		collectExp.setOwnedBody(mapCall);

		return collectExp;
	}

	private ImperativeIterateExp createArrowObjectCall(OclExpression source,
			QvtOParser.ArrowObjectCallContext ctx) {
		// §8.4.7: coll->object(x:T) Type { ... } desugars to coll->xcollect(x | object Type { ... })
		QvtOParser.ObjectExpContext objCtx = ctx.objectExp();

		// Iterator variable from objectIterator: (x : Type), or (x) typed by the source (#341)
		Variable iterVar = OCL.createVariable();
		ImperativeIterateExp collectExp = xcollect(source, iterVar);
		if (objCtx.objectIterator() != null) {
			QvtOParser.ObjectIteratorContext iterCtx = objCtx.objectIterator();
			iterVar.setName(qvtoIdentifierText(iterCtx.qvtoIdentifier()));
			EClassifier iterType = iterCtx.typeExpression() != null
					? resolveTypeExpression(iterCtx.typeExpression()) : inferElementType(source);
			if (iterType != null) {
				iterVar.setType(iterType);
			}
		} else {
			// No explicit iterator — generate synthetic name, infer type from source
			iterVar.setName("_xobj_it");
			EClassifier elementType = inferElementType(source);
			if (elementType != null) {
				iterVar.setType(elementType);
			}
		}

		// Build body: the ObjectExp (visited with the iterator variable in scope)
		QvtoEnvironment savedEnv = this.environment;
		this.environment = this.environment.nested(iterVar);
		ObjectExp objectBody = visitObjectExp(objCtx);
		this.environment = savedEnv;

		collectExp.setOwnedBody(objectBody);
		return collectExp;
	}

	private ImperativeIterateExp createArrowSwitchCall(OclExpression source,
			QvtOParser.ArrowSwitchCallContext ctx) {
		// §8.2.2.8: coll->switch(i) { ... } desugars to coll->xcollect(i | switch { ... }) —
		// and xcollect is an ImperativeIterateExp, so the desugaring builds one
		QvtOParser.SwitchExpContext switchCtx = ctx.switchExp();

		ImperativeIterateExp xcollectExp = IMP.createImperativeIterateExp();
		xcollectExp.setOwnedSource(source);
		xcollectExp.setName("xcollect");

		// Iterator variable from switchIterator: (i) or (i : Type) or (i := expr)
		Variable iterVar = OCL.createVariable();
		if (switchCtx.switchIterator() != null) {
			QvtOParser.SwitchIteratorContext iterCtx = switchCtx.switchIterator();
			iterVar.setName(qvtoIdentifierText(iterCtx.qvtoIdentifier()));
			if (iterCtx.typeExpression() != null) {
				EClassifier iterType = resolveTypeExpression(iterCtx.typeExpression());
				if (iterType != null) {
					iterVar.setType(iterType);
				}
			}
		} else {
			// No explicit iterator — generate synthetic name
			iterVar.setName("_xswitch_it");
			EClassifier elementType = inferElementType(source);
			if (elementType != null) {
				iterVar.setType(elementType);
			}
		}
		xcollectExp.getOwnedIterators().add(iterVar);

		// Build body: the SwitchExp (visited with the iterator variable in scope)
		QvtoEnvironment savedEnv = this.environment;
		this.environment = this.environment.nested(iterVar);
		OclExpression switchBody = buildSwitchExp(switchCtx, null);
		this.environment = savedEnv;

		xcollectExp.setOwnedBody(switchBody);
		return xcollectExp;
	}

	/**
	 * The five imperative iterate variants of QVT v1.3 §8.2.2.7, told apart by name.
	 *
	 * <p>They are not OCL iterators: the spec defines each of them through {@code forEach}, so
	 * they are loops — bounded like one, and {@code break}, {@code continue} and {@code raise}
	 * work inside them. The AST has to say which they are, or the evaluator cannot know (#175).
	 */
	private static final Set<String> IMPERATIVE_ITERATORS = Set.of(
			"xcollect", "xselect", "xselectOne", "xcollectselect", "xcollectselectOne");

	private OclExpression createIteratorExp(OclExpression source,
			QvtOParser.IteratorCallContext ctx, boolean isSafe) {
		String name = qvtoIdentifierText(ctx.qvtoIdentifier());
		boolean imperative = IMPERATIVE_ITERATORS.contains(name);
		ImperativeIterateExp imperativeExp = imperative ? IMP.createImperativeIterateExp() : null;
		IteratorExp exp = imperative ? null : OCL.createIteratorExp();
		LoopExp loop = imperative ? imperativeExp : exp;
		loop.setOwnedSource(source);
		if (imperative) {
			imperativeExp.setName(name);
			imperativeExp.setIsSafe(isSafe);
		} else {
			exp.setIsSafe(isSafe);
			exp.setName(name);
		}

		QvtoEnvironment savedEnv = this.environment;
		EClassifier elementType = inferElementType(source);

		QvtOParser.IteratorVariablesContext varsCtx = ctx.iteratorVariables();
		List<Variable> iterVars = new ArrayList<>();
		for (int i = 0; i < varsCtx.qvtoIdentifier().size(); i++) {
			Variable iterVar = OCL.createVariable();
			iterVar.setName(qvtoIdentifierText(varsCtx.qvtoIdentifier(i)));
			if (i < varsCtx.typeExpression().size() && varsCtx.typeExpression(i) != null) {
				iterVar.setType(resolveTypeExpression(varsCtx.typeExpression(i)));
			} else if (elementType != null) {
				iterVar.setType(elementType);
			}
			iterVars.add(iterVar);
			loop.getOwnedIterators().add(iterVar);
		}
		this.environment = this.environment.nestedIterators(iterVars);

		OclExpression argument = (OclExpression) visit(ctx.expression());
		// §8.2.2.7 notation: the single expression is the body of a collecting variant and the
		// condition of a selecting one
		if (imperative && name.startsWith("xselect")) {
			imperativeExp.setCondition(argument);
		} else {
			loop.setOwnedBody(argument);
		}

		this.environment = savedEnv;
		return imperative ? imperativeExp : exp;
	}

	private LoopExp createIterateExp(OclExpression source,
			QvtOParser.IterateCallContext ctx, boolean isSafe) {
		String name = qvtoIdentifierText(ctx.qvtoIdentifier(0));
		if (IMPERATIVE_ITERATORS.contains(name)) {
			return createTargetIterate(source, ctx, name, isSafe);
		}
		IterateExp exp = OCL.createIterateExp();
		exp.setOwnedSource(source);
		exp.setIsSafe(isSafe);

		QvtoEnvironment savedEnv = this.environment;

		Variable iterVar = OCL.createVariable();
		iterVar.setName(qvtoIdentifierText(ctx.qvtoIdentifier(1)));
		if (ctx.iterType != null) {
			iterVar.setType(resolveTypeExpression(ctx.iterType));
		} else {
			EClassifier elementType = inferElementType(source);
			if (elementType != null) {
				iterVar.setType(elementType);
			}
		}
		exp.getOwnedIterators().add(iterVar);

		Variable accVar = OCL.createVariable();
		accVar.setName(qvtoIdentifierText(ctx.qvtoIdentifier(2)));
		if (ctx.accType != null) {
			accVar.setType(resolveTypeExpression(ctx.accType));
		}
		accVar.setOwnedInit((OclExpression) visit(ctx.expression(0)));
		exp.setOwnedResult(accVar);

		this.environment = this.environment.nestedIterators(List.of(iterVar, accVar));

		exp.setOwnedBody((OclExpression) visit(ctx.expression(1)));

		this.environment = savedEnv;
		return exp;
	}

	/**
	 * §8.2.2.7 target form: {@code list->xcollectselect(i; res = i.prop | not res.startsWith('_'))}
	 * — the body is computed into the target, which the condition then reads. Before #341 it was
	 * built as OCL's iterate, whose accumulator syntax it shares, and the name was ignored.
	 */
	private ImperativeIterateExp createTargetIterate(OclExpression source, QvtOParser.IterateCallContext ctx,
			String name, boolean isSafe) {
		ImperativeIterateExp exp = IMP.createImperativeIterateExp();
		exp.setOwnedSource(source);
		exp.setName(name);
		exp.setIsSafe(isSafe);
		Variable iterVar = OCL.createVariable();
		iterVar.setName(qvtoIdentifierText(ctx.qvtoIdentifier(1)));
		EClassifier iterType = ctx.iterType != null ? resolveTypeExpression(ctx.iterType) : inferElementType(source);
		if (iterType != null) {
			iterVar.setType(iterType);
		}
		exp.getOwnedIterators().add(iterVar);
		Variable target = OCL.createVariable();
		target.setName(qvtoIdentifierText(ctx.qvtoIdentifier(2)));
		if (ctx.accType != null) {
			target.setType(resolveTypeExpression(ctx.accType));
		}
		exp.setTarget(target);
		QvtoEnvironment savedEnv = this.environment;
		try {
			this.environment = this.environment.nested(iterVar);
			exp.setOwnedBody((OclExpression) visit(ctx.expression(0)));
			this.environment = this.environment.nested(target);
			exp.setCondition((OclExpression) visit(ctx.expression(1)));
		} finally {
			this.environment = savedEnv;
		}
		return exp;
	}

	private static final Set<String> ITERATOR_NAMES = Set.of(
			"select", "reject", "collect", "collectNested", "forAll", "exists",
			"any", "one", "isUnique", "sortedBy", "closure");

	private OclExpression createCollectionOperation(OclExpression source,
			QvtOParser.CollectionOperationCallContext ctx, boolean isSafe) {
		String opName = qvtoIdentifierText(ctx.qvtoIdentifier());

		// OCL v2.4 §7.6.3: an iterator whose variable is omitted — ->any(true),
		// ->select(name = 'x') — has an implicit one, and a name in the body may be its
		// property (#299)
		// §8.2.2.7 notation "(<body_or_condition>)": the imperative variants have the implicit
		// iterator too (#341)
		if (IMPERATIVE_ITERATORS.contains(opName) && ctx.argumentList() != null
				&& ctx.argumentList().expression().size() == 1) {
			Variable iterVar = OCL.createVariable();
			iterVar.setName("_implicit");
			EClassifier elementType = inferElementType(source);
			if (elementType != null) {
				iterVar.setType(elementType);
			}
			ImperativeIterateExp exp = IMP.createImperativeIterateExp();
			exp.setOwnedSource(source);
			exp.setName(opName);
			exp.setIsSafe(isSafe);
			exp.getOwnedIterators().add(iterVar);
			QvtoEnvironment savedEnv = this.environment;
			this.environment = this.environment.nestedImplicit(iterVar);
			try {
				OclExpression argument = (OclExpression) visit(ctx.argumentList().expression(0));
				if (opName.startsWith("xselect")) {
					exp.setCondition(argument);
				} else {
					exp.setOwnedBody(argument);
				}
			} finally {
				this.environment = savedEnv;
			}
			return exp;
		}
		if (ITERATOR_NAMES.contains(opName) && ctx.argumentList() != null
				&& ctx.argumentList().expression().size() == 1) {
			Variable iterVar = OCL.createVariable();
			iterVar.setName("_implicit");
			EClassifier elementType = inferElementType(source);
			if (elementType != null) {
				iterVar.setType(elementType);
			}
			QvtoEnvironment savedEnv = this.environment;
			this.environment = this.environment.nestedImplicit(iterVar);
			OclExpression arg;
			try {
				arg = (OclExpression) visit(ctx.argumentList().expression(0));
			} finally {
				this.environment = savedEnv;
			}
			// §8.4.4: ->select(#Type) / ->select(##Type) — a sourceless oclIsKindOf/oclIsTypeOf
			// is a type check on the iterator
			if (arg instanceof OperationCallExp shorthand
					&& shorthand.getOwnedSource() == null
					&& ("oclIsKindOf".equals(shorthand.getName())
						|| "oclIsTypeOf".equals(shorthand.getName()))) {
				return desugarShorthandIterator(source, opName, shorthand, isSafe);
			}
			IteratorExp iterExp = OCL.createIteratorExp();
			iterExp.setOwnedSource(source);
			iterExp.setName(opName);
			iterExp.setIsSafe(isSafe);
			iterExp.getOwnedIterators().add(iterVar);
			iterExp.setOwnedBody(arg);
			return iterExp;
		}

		OperationCallExp exp = OCL.createOperationCallExp();
		exp.setOwnedSource(source);
		exp.setIsSafe(isSafe);

		if (ctx.argumentList() != null) {
			for (QvtOParser.ExpressionContext argCtx : ctx.argumentList().expression()) {
				exp.getOwnedArguments().add((OclExpression) visit(argCtx));
			}
		}

		resolveOperation(exp, opName);
		return exp;
	}

	/**
	 * Desugars {@code ->select(#Type)} into {@code ->select(_it | _it.oclIsKindOf(Type))}.
	 */
	private IteratorExp desugarShorthandIterator(OclExpression source, String iterName,
			OperationCallExp shorthand, boolean isSafe) {
		IteratorExp iterExp = OCL.createIteratorExp();
		iterExp.setOwnedSource(source);
		iterExp.setName(iterName);
		iterExp.setIsSafe(isSafe);

		Variable iterVar = OCL.createVariable();
		iterVar.setName("_hash_it");
		EClassifier elementType = inferElementType(source);
		if (elementType != null) {
			iterVar.setType(elementType);
		}
		iterExp.getOwnedIterators().add(iterVar);

		// Set iterator variable as source of the type check
		VariableExp iterRef = OCL.createVariableExp();
		iterRef.setReferredVariable(iterVar);
		shorthand.setOwnedSource(iterRef);

		iterExp.setOwnedBody(shorthand);
		return iterExp;
	}

	private VariableExp createVariableExp(Variable variable) {
		VariableExp exp = OCL.createVariableExp();
		exp.setReferredVariable(variable);
		exp.setType(variable.getType());
		return exp;
	}

	/**
	 * A bare name inside an iterator: the property of the innermost implicit source whose class
	 * has one of that name (OCL v2.4 §9.4.1 [10], §7.8). The sources are the iterators without a
	 * name and, as in OCL since #320, the named iterator variables — {@code ->collect(p | name)}
	 * is p's name. An iterator without a name whose element type is unknown here takes the name
	 * at run time, as for any property this parser cannot resolve; a named one of unknown type
	 * does not, so a name in scope elsewhere keeps its meaning.
	 */
	private Optional<OclExpression> resolveOnImplicitIterator(String name) {
		for (Variable source : environment.lookupImplicitSources()) {
			boolean anonymous = source.getName() != null && source.getName().startsWith("_implicit");
			if (source.getType() instanceof EClass eClass) {
				if (eClass.getEStructuralFeature(name) != null) {
					return Optional.of(implicitProperty(source, name));
				}
			} else if (anonymous) {
				// A data-typed element has no properties; a type name stays a type
				if (source.getType() != null || findInDeclaredPackages(name) != null) {
					return Optional.empty();
				}
				return Optional.of(implicitProperty(source, name));
			}
		}
		return Optional.empty();
	}

	private PropertyCallExp implicitProperty(Variable source, String name) {
		PropertyCallExp exp = OCL.createPropertyCallExp();
		exp.setIsImplicit(true);
		exp.setOwnedSource(createVariableExp(source));
		resolveProperty(exp, name);
		return exp;
	}

	private OclExpression resolveImplicitProperty(String name) {
		// Try to resolve as a classifier (type reference) first
		EClassifier classifier = findInDeclaredPackages(name);
		if (classifier == null) {
			// A name that is nowhere yet may be an intermediate class of a module this unit
			// extends — Tmp.allInstances() names a type, not a variable (§8.2.1.4, #484)
			classifier = deferredType(name);
		}
		if (classifier != null) {
			TypeExp typeExp = OCL.createTypeExp();
			typeExp.setReferredType(classifier);
			return typeExp;
		}
		// Fall back to unresolved variable reference
		Variable extVar = OCL.createVariable();
		extVar.setName(name);
		return createVariableExp(extVar);
	}

	/**
	 * {@code Enum::LITERAL}, in the packages the unit declared. §8.4.8.1: "If the resolution rule
	 * provides more than one result, the specification is erroneous" — two metamodels of one
	 * transformation may each have a {@code Kind}, and the first declared used to win in silence,
	 * which bound the literal to the wrong enumeration (#451).
	 *
	 * @return the literal expression, or {@code null} if no declared package has that literal
	 */
	private EnumLiteralExp tryResolveEnumLiteral(List<String> segments) {
		String enumName = segments.get(0);
		String literalName = segments.get(1);
		EEnumLiteral first = null;
		for (EPackage pkg : declaredScope()) {
			EEnumLiteral found = findEnumLiteralIn(pkg, enumName, literalName);
			if (found == null || found == first) {
				continue;
			}
			if (first != null) {
				diagnostics.add(positions.at("Enumeration '" + enumName + "' is ambiguous: "
						+ qualified(first.getEEnum()) + " and " + qualified(found.getEEnum())
						+ "; qualify the literal with its package (§8.4.8.1)"));
				break;
			}
			first = found;
		}
		return first != null ? enumLiteralExp(first) : null;
	}

	/**
	 * {@code pkg::Enum::LITERAL}: the enumeration named by every segment but the last, and that
	 * last segment as one of its literals.
	 *
	 * @return the literal expression, the enumeration itself where the literal is unknown — the
	 *         miss is reported — or {@code null} where the path names no enumeration
	 */
	private OclExpression qualifiedEnumLiteral(List<String> segments) {
		EClassifier named = findClassifier(segments.subList(0, segments.size() - 1));
		if (!(named instanceof EEnum eEnum)) {
			return null;
		}
		String literalName = segments.get(segments.size() - 1);
		EEnumLiteral literal = eEnum.getEEnumLiteral(literalName);
		if (literal != null) {
			return enumLiteralExp(literal);
		}
		diagnostics.add(positions.at("Unknown enumeration literal (" + String.join("::", segments) + ")"));
		TypeExp placeholder = OCL.createTypeExp();
		placeholder.setReferredType(eEnum);
		return placeholder;
	}

	private static EnumLiteralExp enumLiteralExp(EEnumLiteral literal) {
		EnumLiteralExp exp = OCL.createEnumLiteralExp();
		exp.setReferredLiteral(literal);
		return exp;
	}

	private static EEnumLiteral findEnumLiteralIn(EPackage pkg, String enumName, String literalName) {
		for (EClassifier classifier : pkg.getEClassifiers()) {
			if (classifier instanceof EEnum eEnum && eEnum.getName().equals(enumName)) {
				EEnumLiteral literal = eEnum.getEEnumLiteral(literalName);
				if (literal != null) {
					return literal;
				}
			}
		}
		return null;
	}

	private OclExpression resolveQualifiedName(List<String> segments) {
		EClassifier resolved = resolveClassifier(segments);
		TypeExp exp = OCL.createTypeExp();
		exp.setReferredType(resolved);
		return exp;
	}

	private CollectionType createCollectionTypeForFeature(EStructuralFeature feature) {
		CollectionType colType = OCL.createCollectionType();
		colType.setElementType(feature.getEType());
		if (feature instanceof EReference ref) {
			if (ref.isOrdered()) {
				colType.setKind(ref.isUnique() ? CollectionKind.ORDERED_SET : CollectionKind.SEQUENCE);
			} else {
				colType.setKind(ref.isUnique() ? CollectionKind.SET : CollectionKind.BAG);
			}
		} else {
			colType.setKind(CollectionKind.SEQUENCE);
		}
		return colType;
	}

	private EClassifier copyType(EClassifier type) {
		if (type instanceof CollectionType colType) {
			CollectionType copy = OCL.createCollectionType();
			if (colType.getElementType() != null) {
				copy.setElementType(copyType(colType.getElementType()));
			}
			copy.setKind(colType.getKind());
			return copy;
		}
		return type;
	}

	/**
	 * The expressions of a block: its statements, and the last expression, which needs no ';'
	 * (§8.4 <expression_list> ::= <expression_semi_list> ';'?, #346).
	 */
	List<OclExpression> blockContents(QvtOParser.BlockContext ctx) {
		return blockContents(ctx.statement(), ctx.last);
	}

	List<OclExpression> blockContents(QvtOParser.BlockExpContext ctx) {
		return blockContents(ctx.statement(), ctx.last);
	}

	private List<OclExpression> blockContents(List<QvtOParser.StatementContext> statements,
			QvtOParser.ExpressionContext last) {
		List<OclExpression> contents = new ArrayList<>();
		for (QvtOParser.StatementContext stmtCtx : statements) {
			OclExpression stmtExpr = buildStatement(stmtCtx);
			if (stmtExpr != null) {
				contents.add(stmtExpr);
			}
		}
		if (last != null) {
			contents.add((OclExpression) visit(last));
		}
		return contents;
	}

	private BlockExp buildBlock(QvtOParser.BlockContext ctx) {
		BlockExp block = IMP.createBlockExp();
		for (OclExpression stmtExpr : blockContents(ctx)) {
			block.getBody().add(stmtExpr);
		}
		return block;
	}

	private Variable buildVarFromDeclarator(QvtOParser.VarDeclaratorContext ctx) {
		Variable var = OCL.createVariable();
		var.setName(qvtoIdentifierText(ctx.qvtoIdentifier()));
		if (ctx.typeExpression() != null) {
			var.setType(resolveTypeExpression(ctx.typeExpression()));
		}
		if (ctx.expression() != null) {
			OclExpression init = (OclExpression) visit(ctx.expression());
			var.setOwnedInit(init);
			// Infer type from init expression if not explicitly declared
			if (var.getType() == null && init != null && init.getType() != null) {
				var.setType(copyType(init.getType()));
			}
		}
		return var;
	}

	private VariableInitExp buildVariableInitExp(QvtOParser.VarDeclaratorContext ctx) {
		VariableInitExp initExp = IMP.createVariableInitExp();

		Variable var = buildVarFromDeclarator(ctx);
		initExp.setReferredVariable(var);
		positionAt(ctx.getStart().getLine(), ctx.getStart().getCharPositionInLine());
		checkVariableInit(var);

		// §8.2.2.10: '::=' notation — withResult=true, the expression returns the init value
		if (ctx.varInitOp() != null && ctx.varInitOp().getText().equals("::=")) {
			initExp.setWithResult(true);
		}

		// Register in current environment
		this.environment = this.environment.nested(var);

		return initExp;
	}

	private void buildResolveArgs(ResolveExp exp, QvtOParser.ResolveArgsContext ctx) {
		if (ctx.resolveTarget() != null) {
			Variable target = OCL.createVariable();
			if (ctx.resolveTarget() instanceof QvtOParser.NamedResolveTargetContext named) {
				target.setName(qvtoIdentifierText(named.qvtoIdentifier()));
				target.setType(resolveTypeExpression(named.typeExpression()));
			} else if (ctx.resolveTarget() instanceof QvtOParser.TypeOnlyResolveTargetContext typeOnly) {
				target.setName("_it");
				target.setType(resolveTypeExpression(typeOnly.typeExpression()));
			}
			exp.setTarget(target);
		}
		if (ctx.expression() != null) {
			// The condition refers to the target variable it declares (#384)
			QvtoEnvironment savedEnv = this.environment;
			if (exp.getTarget() != null) {
				this.environment = this.environment.nested(exp.getTarget());
			}
			try {
				exp.setCondition((OclExpression) visit(ctx.expression()));
			} finally {
				this.environment = savedEnv;
			}
		}
	}

	private LogExp buildLogExp(QvtOParser.LogCallExpContext ctx) {
		LogExp logExp = IMP.createLogExp();
		logExp.setName("log");

		if (ctx.argumentList() != null) {
			for (QvtOParser.ExpressionContext argCtx : ctx.argumentList().expression()) {
				logExp.getOwnedArguments().add((OclExpression) visit(argCtx));
			}
		}

		if (ctx.expression() != null) {
			logExp.setCondition((OclExpression) visit(ctx.expression()));
		}

		return logExp;
	}

	// ==================== Utility ====================

	private List<String> pathNameSegments(QvtOParser.PathNameContext ctx) {
		return nameSegments(ctx);
	}

	/**
	 * The names of a path, in the order they were written. §7.4.11: after a '::' a restricted
	 * word is an ordinary name, and the parser hands it over as a {@code pathSegment} of its own
	 * rather than as a {@code qvtoIdentifier} (#453).
	 */
	static List<String> nameSegments(ParserRuleContext ctx) {
		List<String> segments = new ArrayList<>();
		for (ParseTree child : ctx.children) {
			if (child instanceof QvtOParser.QvtoIdentifierContext id) {
				segments.add(qvtoIdentifierText(id));
			} else if (child instanceof QvtOParser.PathSegmentContext segment) {
				segments.add(segment.qvtoIdentifier() != null
						? qvtoIdentifierText(segment.qvtoIdentifier())
						: segment.getText());
			}
		}
		return segments;
	}

	/**
	 * §8.2.1.10: Resolve the context type from a scoped name (e.g., String::wrap, Integer::doubled,
	 * SourceElement::toTarget). Returns null if no context prefix present.
	 */
	EClassifier resolveContextType(QvtOParser.ScopedNameContext ctx) {
		if (ctx.primitiveType() != null) {
			return createPrimitiveType(ctx.primitiveType().getText());
		}
		if (ctx.collectionType() != null) {
			return resolveCollectionType(ctx.collectionType());
		}
		// §8.4.7: scoped_identifier ::= identifier ('::' identifier)*
		// Context type = all segments except the last (operation name)
		List<String> segments = nameSegments(ctx);
		if (segments.size() >= 2) {
			segments.remove(segments.size() - 1);
			return resolveClassifier(segments);
		}
		return null;
	}

	/**
	 * §8.1.11.4: Creates a MappingOperation stub from a scopedName for resolveIn references.
	 * The scoped name may be "ContextType::mappingName" or just "mappingName".
	 * Only the operation name is used for trace lookup at runtime.
	 */
	private MappingOperation resolveInMapping(QvtOParser.ScopedNameContext ctx) {
		String fullName = scopedNameText(ctx);
		// Extract just the operation name (last segment after ::)
		String mappingName = fullName.contains("::")
				? fullName.substring(fullName.lastIndexOf("::") + 2)
				: fullName;
		MappingOperation stub = QVTO.createMappingOperation();
		stub.setName(mappingName);
		// The context type tells SourceElement::toT from SourceContainer::toT (§8.2.1.23, #334)
		if (fullName.contains("::")) {
			String typeName = fullName.substring(0, fullName.lastIndexOf("::"));
			EClassifier contextType = findClassifier(typeName.contains("::")
					? typeName.substring(typeName.lastIndexOf("::") + 2) : typeName);
			if (contextType != null) {
				VarParameter context = QVTO.createVarParameter();
				context.setName("self");
				context.setEType(contextType);
				stub.setContext(context);
			}
		}
		return stub;
	}

	String scopedNameText(QvtOParser.ScopedNameContext ctx) {
		// §8.1.9: Contextual operations on primitive types (e.g., query String::wrap())
		if (ctx.primitiveType() != null) {
			return ctx.primitiveType().getText()
					+ "::" + qvtoIdentifierText(ctx.qvtoIdentifier(0));
		}
		// §8.1.9: Contextual operations on collection types (e.g., query Collection(Real)::op())
		if (ctx.collectionType() != null) {
			return ctx.collectionType().getText()
					+ "::" + qvtoIdentifierText(ctx.qvtoIdentifier(0));
		}
		// §8.4.7: scoped_identifier ::= identifier ('::' identifier)*
		// §8.4.8 transformation_id ':::' — the mapping is found by its name and type (#346)
		List<String> parts = nameSegments(ctx);
		if (ctx.transformationId != null) {
			parts.remove(0);
		}
		return String.join("::", parts);
	}

	/**
	 * The name a mapping call is resolved by. §8.4.8 <mapping_id> ::= (<transformation_id> ':::')?
	 * (<type_id> '::')? <mapping_name>: the qualifiers say where the mapping is defined, and the
	 * candidates are chosen by the source's type anyway (§8.1.14) — so only the name is kept. A
	 * qualified name used to reach the OCL engine verbatim and found no operation (#346).
	 */
	String mappingName(QvtOParser.ScopedNameContext ctx) {
		String qualified = scopedNameText(ctx);
		int separator = qualified.lastIndexOf("::");
		return separator < 0 ? qualified : qualified.substring(separator + 2);
	}

		String qualifiedNameText(QvtOParser.QualifiedNameContext ctx) {
		List<String> parts = new ArrayList<>();
		for (QvtOParser.QvtoIdentifierContext idCtx : ctx.qvtoIdentifier()) {
			parts.add(qvtoIdentifierText(idCtx));
		}
		return String.join(".", parts);
	}

	static String qvtoIdentifierText(QvtOParser.QvtoIdentifierContext ctx) {
		if (ctx.ESCAPED_IDENTIFIER() != null) {
			// G-01: Strip _' prefix and ' suffix, unescape '' → '
			String raw = ctx.ESCAPED_IDENTIFIER().getText();
			String inner = raw.substring(2, raw.length() - 1);
			return inner.replace("''", "'");
		}
		return ctx.getText();
	}

	static CollectionKind resolveCollectionKind(String kindText) {
		return switch (kindText) {
			case "Set" -> CollectionKind.SET;
			case "OrderedSet" -> CollectionKind.ORDERED_SET;
			case "Bag" -> CollectionKind.BAG;
			case "Sequence", "List" -> CollectionKind.SEQUENCE; // D26: List alias for Sequence
			default -> CollectionKind.COLLECTION;
		};
	}

	private String unescapeString(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '\\' && i + 1 < s.length()) {
				char next = s.charAt(i + 1);
				switch (next) {
					case 'n' -> { sb.append('\n'); i++; }
					case 't' -> { sb.append('\t'); i++; }
					case 'r' -> { sb.append('\r'); i++; }
					case 'f' -> { sb.append('\f'); i++; }
					case 'b' -> { sb.append('\b'); i++; }
					case '\\' -> { sb.append('\\'); i++; }
					case '\'' -> { sb.append('\''); i++; }
					case '"' -> { sb.append('"'); i++; }
					case '0', '1', '2', '3', '4', '5', '6', '7' -> {
						// Octal escape: \0 to \377
						int start = i + 1;
						int end = start + 1;
						while (end < s.length() && end - start < 3
								&& s.charAt(end) >= '0' && s.charAt(end) <= '7') {
							end++;
						}
						int octalVal = Integer.parseInt(s.substring(start, end), 8);
						sb.append((char) octalVal);
						i = end - 1;
					}
					default -> { sb.append(c); } // unknown escape, keep backslash
				}
			} else {
				sb.append(c);
			}
		}
		return sb.toString();
	}
}
