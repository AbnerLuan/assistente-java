package br.com.confirmia.assistente.painel;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;

/**
 * GET /api/docs e /api/docs/integracao (rotas.py:1909-1947): os guias {@code .md} lidos a cada pedido de
 * {@code assistente.docs.dir}. O BOM sai (utf-8-sig), as quebras viram LF (read_text) e o nome nas mensagens é sempre
 * {@code docs/<arquivo>}, nunca o caminho absoluto.
 */
@RestController
class DocsController {

	private static final String TIPO = "text/markdown; charset=utf-8";

	private final Path pasta;
	private final Perfil perfil;

	DocsController(@Value("${assistente.docs.dir:docs}") String pasta, Perfil perfil) {
		this.pasta = Path.of(pasta);
		this.perfil = perfil;
	}

	@GetMapping("/api/docs")
	@ExigePermissao(funcao = CatalogoDePermissoes.LIVRE)
	ResponseEntity<byte[]> guia() {
		return markdown(perfil.atendimento() ? "guia-atendimento.md" : "guia.md", "Guia");
	}

	@GetMapping("/api/docs/integracao")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_integracao", nivel = "ver")
	ResponseEntity<byte[]> contrato() {
		return markdown("contrato-gateway-empresa.md", "Contrato");
	}

	private ResponseEntity<byte[]> markdown(String arquivo, String oQue) {
		String nome = "docs/" + arquivo;
		byte[] bytes;
		try {
			bytes = Files.readAllBytes(pasta.resolve(arquivo));
		}
		catch (NoSuchFileException ausente) {
			throw new ErroHttp(404, oQue + " não encontrado: crie " + nome + " na raiz do projeto");
		}
		catch (IOException ilegivel) {
			// Pasta no lugar do arquivo ou sem permissão; o caminho absoluto não vai para a resposta
			throw new ErroHttp(409, nome + " não pôde ser lido: confira se é um arquivo e se há permissão de leitura");
		}
		String texto;
		try {
			texto = StandardCharsets.UTF_8.newDecoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(bytes))
					.toString();
		}
		catch (CharacterCodingException naoUtf8) {
			throw new ErroHttp(422, nome + " não está em UTF-8: salve o arquivo como UTF-8");
		}
		if (texto.startsWith("﻿")) {
			texto = texto.substring(1);
		}
		texto = texto.replace("\r\n", "\n").replace('\r', '\n');
		return ResponseEntity.ok().header(HttpHeaders.CONTENT_TYPE, TIPO).body(texto.getBytes(StandardCharsets.UTF_8));
	}
}
