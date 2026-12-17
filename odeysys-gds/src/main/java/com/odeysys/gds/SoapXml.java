package com.odeysys.gds;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Writing and reading the plain XML of the GDS SOAP services. */
public final class SoapXml {

    private SoapXml() {
    }

    /** Text safe in an element or a double-quoted attribute. */
    public static String escape(String value) {
        return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    /** Empty when the answer is missing or not XML; a document type is refused (external entities). */
    public static Optional<Document> parse(byte[] xml) {
        if (xml == null || xml.length == 0) {
            return Optional.empty();
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            return Optional.of(builder.parse(new ByteArrayInputStream(xml)));
        } catch (ParserConfigurationException | SAXException | IOException e) {
            return Optional.empty();
        }
    }

    /** Every element of this name below the node, in document order, whatever its namespace. */
    public static List<Element> all(Node node, String name) {
        NodeList nodes = node instanceof Document document ? document.getElementsByTagNameNS("*", name)
                : ((Element) node).getElementsByTagNameNS("*", name);
        List<Element> elements = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            elements.add((Element) nodes.item(i));
        }
        return elements;
    }

    public static Optional<Element> first(Node node, String name) {
        return all(node, name).stream().findFirst();
    }

    /** The direct children of this name. */
    public static List<Element> children(Element parent, String name) {
        return all(parent, name).stream().filter(e -> e.getParentNode() == parent).toList();
    }

    /** The {@code faultstring} of a SOAP fault, "" when it has none; empty without a fault. */
    public static Optional<String> fault(Document document) {
        return first(document, "Fault").map(fault -> first(fault, "faultstring").map(Element::getTextContent)
                .map(String::trim).orElse(""));
    }
}
