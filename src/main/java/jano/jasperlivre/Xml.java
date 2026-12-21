package jano.jasperlivre;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/**
 * Leitores de XML protegidos: um arquivo recebido de fora (.jrxml, extensão de fonte, área de transferência)
 * não consegue fazer o editor ler outros arquivos do computador nem acessar a rede por entidades ou DTDs
 * externos, nem travá-lo com entidades que se multiplicam ("billion laughs").
 * Todo XML lido pelo editor passa por aqui.
 */
final class Xml {

    private Xml() {}

    /**
     * Aceita a declaração DOCTYPE (os .jrxml antigos, do JasperReports 3, trazem o DTD), mas nunca a carrega
     * e não resolve entidades externas.
     */
    static DocumentBuilder leitor() {
        return construir(false);
    }

    /** Recusa qualquer DOCTYPE: para XML que o editor mesmo gerou (área de transferência, trechos do formato 7). */
    static DocumentBuilder leitorSemDoctype() {
        return construir(true);
    }

    private static DocumentBuilder construir(boolean semDoctype) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);   // limites de expansão de entidades
            if (semDoctype) f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            DocumentBuilder b = f.newDocumentBuilder();
            b.setEntityResolver((publico, sistema) -> new org.xml.sax.InputSource(new java.io.StringReader("")));
            b.setErrorHandler(new org.xml.sax.helpers.DefaultHandler() {   // o erro vira exceção, sem "[Fatal Error]" no terminal
                @Override public void fatalError(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException { throw e; }
                @Override public void error(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException { throw e; }
            });
            return b;
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("leitor de XML sem suporte às proteções", e);
        }
    }
}
