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
package org.eclipse.fennec.m2x.qvto.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EClassifier;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.EcoreFactory;
import org.eclipse.emf.ecore.EcorePackage;
import org.eclipse.emf.ecore.impl.EPackageRegistryImpl;
import org.eclipse.fennec.m2x.model.qvtoperational.ImperativeOperation;
import org.eclipse.fennec.m2x.model.qvtoperational.OperationalTransformation;
import org.eclipse.fennec.m2x.ocl.api.OclConfiguration;
import org.eclipse.fennec.m2x.ocl.api.OclEngine;
import org.eclipse.fennec.m2x.ocl.api.OclParseException;
import org.eclipse.fennec.m2x.ocl.engine.OclEngines;
import org.eclipse.fennec.m2x.ocl.parser.OclParserSupport;
import org.eclipse.fennec.m2x.qvto.api.QvtoConfiguration;
import org.eclipse.fennec.m2x.qvto.api.QvtoEngine;
import org.eclipse.fennec.m2x.qvto.api.QvtoParseException;
import org.eclipse.fennec.m2x.qvto.engine.QvtoEngines;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * OCL v2.4 §7.4.11: "A restricted word can only be used as a name when preceded by a '::'".
 * QVT-O takes its path names from OCL (§8.4.7), so a classifier called {@code Set} or
 * {@code String} is reached as {@code mm::Set}, as the OCL engine already reaches it (#453).
 */
class QvtoRestrictedWordNameTest {

	/** The names {@code restrictedWord} admits, read from the grammar beside the parser. */
	private static final List<String> RESTRICTED_WORDS = restrictedWords();

	private static final String NS_URI = "http://example.org/m2x/qvto/restricted-words";

	@Test
	@DisplayName("every restricted word names a classifier of the metamodel when a scope precedes it")
	void everyRestrictedWordAfterTheScope_namesAClassifier() {
		List<String> rejected = new ArrayList<>();
		for (String word : RESTRICTED_WORDS) {
			try {
				parse(probe("rw::" + word));
			} catch (QvtoParseException notAName) {
				rejected.add(word);
			}
		}
		assertEquals(List.of(), rejected, "restricted words the parser still refuses as names");
	}

	@Test
	@DisplayName("the OCL engine accepts the same names — QVT-O may not refuse what OCL admits")
	void theOclEngineAcceptsTheSameNames() {
		EPackage rw = restrictedWordPackage();
		EPackage.Registry registry = new EPackageRegistryImpl();
		registry.put(NS_URI, rw);
		OclEngine ocl = OclEngines.create(new OclParserSupport(registry));
		EClass item = (EClass) rw.getEClassifier("Item");

		List<String> rejected = new ArrayList<>();
		for (String word : RESTRICTED_WORDS) {
			try {
				ocl.parse("self.oclIsKindOf(rw::" + word + ")", item);
			} catch (OclParseException notAName) {
				rejected.add(word);
			}
		}
		assertEquals(List.of(), rejected, "restricted words the OCL engine refuses as names");
	}

	@Test
	@DisplayName("a mapping is defined on such a classifier — rw::Set::toItem()")
	void aMappingOnARestrictedWordClassifier_hasThatContextType() throws Exception {
		EPackage rw = restrictedWordPackage();
		EClassifier set = rw.getEClassifier("Set");

		OperationalTransformation t = engine(rw).parse("""
				modeltype RW uses '%s';
				transformation T(in s : RW, out o : RW);
				main() {}
				mapping rw::Set::toItem() : rw::Item { }
				""".formatted(NS_URI), "T");

		ImperativeOperation mapping = mapping(t, "toItem");

		assertSame(set, mapping.getContext().getEType());
	}

	@Test
	@DisplayName("without a scope before it a restricted word is still its own type")
	void aRestrictedWordAlone_staysTheCollectionType() {
		assertThrows(QvtoParseException.class, () -> parse(probe("Set")),
				"§7.4.11: a restricted word is a name only after a '::'");
	}

	@Test
	@DisplayName("Set(String) still reads as the collection type, not as a path")
	void theCollectionType_isUnchanged() throws Exception {
		EPackage rw = restrictedWordPackage();
		assertNotNull(engine(rw).parse("""
				modeltype RW uses '%s';
				transformation T(in s : RW);
				main() {}
				query Item::probe() : Set(String) { Set{'a'} }
				""".formatted(NS_URI), "T"));
	}

	// ==================== Helpers ====================

	/** The mapping of that name on the transformation's module class. */
	private static ImperativeOperation mapping(OperationalTransformation t, String name) {
		return t.getEClassifiers().stream()
				.filter(EClass.class::isInstance).map(EClass.class::cast)
				.filter(c -> c.getName().equals(t.getName()))
				.flatMap(c -> c.getEOperations().stream())
				.filter(ImperativeOperation.class::isInstance).map(ImperativeOperation.class::cast)
				.filter(op -> name.equals(op.getName()))
				.findFirst().orElseGet(() -> fail("no mapping '" + name + "' in " + t.getName()));
	}

	/** The alternatives of the {@code restrictedWord} rule of {@code Ocl.g4}. */
	private static List<String> restrictedWords() {
		String grammar;
		try (InputStream in = QvtoRestrictedWordNameTest.class.getResourceAsStream("/grammar/Ocl.g4")) {
			assertNotNull(in, "/grammar/Ocl.g4 has to be on the classpath");
			grammar = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			return fail("cannot read /grammar/Ocl.g4", e);
		}
		Matcher rule = Pattern.compile("(?m)^restrictedWord\\s*:(.*?);", Pattern.DOTALL).matcher(grammar);
		assertTrue(rule.find(), "Ocl.g4 has to declare a restrictedWord rule");
		List<String> words = new ArrayList<>();
		Matcher word = Pattern.compile("'([A-Za-z][A-Za-z0-9_]*)'").matcher(rule.group(1));
		while (word.find()) {
			words.add(word.group(1));
		}
		assertTrue(words.contains("Set"), "'Set' has to be one of them");
		return words;
	}

	/** {@code Item} and one classifier per restricted word. */
	private static EPackage restrictedWordPackage() {
		EPackage rw = EcoreFactory.eINSTANCE.createEPackage();
		rw.setName("rw");
		rw.setNsPrefix("rw");
		rw.setNsURI(NS_URI);
		EClass item = EcoreFactory.eINSTANCE.createEClass();
		item.setName("Item");
		rw.getEClassifiers().add(item);
		for (String word : RESTRICTED_WORDS) {
			EClass named = EcoreFactory.eINSTANCE.createEClass();
			named.setName(word);
			named.getESuperTypes().add(item);
			rw.getEClassifiers().add(named);
		}
		return rw;
	}

	private static String probe(String type) {
		return """
				modeltype RW uses '%s';
				transformation T(in s : RW);
				main() {}
				query Item::probe() : Boolean { self.oclIsKindOf(%s) }
				""".formatted(NS_URI, type);
	}

	private static OperationalTransformation parse(String source) throws QvtoParseException {
		return engine(restrictedWordPackage()).parse(source, "T");
	}

	private static QvtoEngine engine(EPackage rw) {
		return QvtoEngines.create(QvtoConfiguration
				.builder(OclConfiguration.builder(new OclParserSupport()).build())
				.registerPackage(rw).registerPackage(EcorePackage.eINSTANCE).build());
	}
}
