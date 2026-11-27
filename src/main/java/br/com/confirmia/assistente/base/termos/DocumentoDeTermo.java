package br.com.confirmia.assistente.base.termos;

/** Um documento versionado do manifesto: a versão vigente, o hash do texto dela e se uma versão nova prende o responsável até um novo aceite (D8). */
public record DocumentoDeTermo(String codigo, String titulo, String versao, boolean exigeNovoAceite, String sha256) {
}
