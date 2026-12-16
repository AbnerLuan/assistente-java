package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaConta;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec C, C1, D8, CAC.4 e CAC.5: os termos vigentes são públicos (com o SHA-256 do arquivo), o responsável aceita a versão vigente (linha em {@code aceite} com
 * documento, versão, hash, data, IP, agente e origem), a equipe registra o aceite manual (WhatsApp) com a evidência, e o cliente A não vê os aceites de B.
 */
class AceitesTest extends BaseDaConta {

	/** A versão vigente de cada documento: a política de privacidade na 5 (spec LD), contrato, termos de uso e termo do teste na 4, o resto na 3. */
	private static String versaoVigente(String documento) {
		return "privacidade".equals(documento) ? "5" : java.util.Set.of("termos-de-uso", "contrato-de-servico", "termo-do-teste").contains(documento) ? "4"
				: "3";
	}

	private static final String AGENTE = "Mozilla/5.0 (teste)";

	private String sha256Do(String arquivo) throws Exception {
		try (var entrada = getClass().getResourceAsStream("/termos/" + arquivo)) {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(entrada.readAllBytes()));
		}
	}

	@Test
	void cac4_os_termos_vigentes_sao_publicos_com_o_hash_do_arquivo() throws Exception {
		var r = obter("/api/conta/termos", null);
		assertThat(status(r)).isEqualTo(200);
		var lista = corpo(r);
		assertThat(lista).hasSize(6);
		var codigos = new java.util.ArrayList<String>();
		lista.forEach(d -> codigos.add(d.get("documento").asString()));
		assertThat(codigos).containsExactly("termos-de-uso", "privacidade", "contrato-de-servico", "tratamento-de-dados", "termo-do-teste",
				"termo-de-risco-da-conexao");
		for (var d : lista) {
			assertThat(d.propertyNames()).containsExactly("documento", "titulo", "versao", "sha256", "exige_novo_aceite");
			assertThat(d.get("versao").asString())
					.isEqualTo(versaoVigente(d.get("documento").asString()));
			assertThat(d.get("sha256").asString())
					.isEqualTo(sha256Do(d.get("documento").asString()
							+ "/" + versaoVigente(d.get("documento").asString()) + ".md"));
			assertThat(d.get("exige_novo_aceite").asBoolean()).isFalse();
		}
	}

	@Test
	void o_texto_de_uma_versao_e_markdown_e_o_que_nao_existe_da_404() {
		var r = obter("/api/conta/termos/termos-de-uso/4", null);
		assertThat(status(r)).isEqualTo(200);
		assertThat(r.getResponse().getContentType()).startsWith("text/markdown");
		assertThat(texto(r)).startsWith("# Termos de uso");
		// Spec Z, N1: a versão 1 deixou de ser pública (só o cliente que a aceitou a lê; ver n1_...)
		assertThat(status(obter("/api/conta/termos/termos-de-uso/1", null))).isEqualTo(404);
		// Spec CN, CN1: com a v3 vigente, a v2 também deixou de ser pública
		assertThat(status(obter("/api/conta/termos/termos-de-uso/2", null))).isEqualTo(404);
		// Spec AS (CAAS.13): com a v4 vigente, a v3 também deixou de ser pública
		assertThat(status(obter("/api/conta/termos/termos-de-uso/3", null))).isEqualTo(404);
		for (String caminho : List.of("/api/conta/termos/termos-de-uso/5", "/api/conta/termos/nao-existe/2", "/api/conta/termos/termos-de-uso/..%2F1",
				"/api/conta/termos/..%2Ftermos/1", "/api/conta/termos/termos-de-uso/%00")) {
			// o firewall do Spring recusa a barra codificada (400) antes de chegar à rota; o resto é 404
			assertThat(status(obter(caminho, null))).as(caminho).isIn(400, 404);
		}
	}

	/** Spec Z, N1 (CAZ.16): a vigente é de todos; uma versão anterior só do cliente cujo aceite registrado é dela; o resto é o 404 de versão que não existe. */
	@Test
	void n1_versao_anterior_so_para_o_cliente_que_a_aceitou() {
		var a = criarCliente("Clínica A", "a@exemplo.com.br");
		var b = criarCliente("Clínica B", "b@exemplo.com.br");
		liberarDaTrocaDeSenha(a);
		liberarDaTrocaDeSenha(b);
		PostgresDeTeste.compartilhado().semearComoDono(a.clienteId(),
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termos-de-uso', '1', 'x', now(), 'painel')");
		String doA = tokenDoUsuarioNoCliente(a.usuarioId());
		String doB = tokenDoUsuarioNoCliente(b.usuarioId());
		// anônimo: a vigente lê; a v1 e a que não existe dão o mesmo 404, com o mesmo corpo
		assertThat(status(obter("/api/conta/termos/termos-de-uso/4", null))).isEqualTo(200);
		var anonimoV1 = obter("/api/conta/termos/termos-de-uso/1", null);
		var inexistente = obter("/api/conta/termos/termos-de-uso/9", null);
		assertThat(status(anonimoV1)).isEqualTo(404);
		assertThat(texto(anonimoV1)).isEqualTo(texto(inexistente));
		// o cliente que aceitou a v1 a lê (e a vigente também)
		var lida = obter("/api/conta/termos/termos-de-uso/1", doA);
		assertThat(status(lida)).isEqualTo(200);
		assertThat(lida.getResponse().getContentType()).startsWith("text/markdown");
		assertThat(status(obter("/api/conta/termos/termos-de-uso/4", doA))).isEqualTo(200);
		// ele só lê o que aceitou: outro documento na v1 segue 404
		assertThat(status(obter("/api/conta/termos/privacidade/1", doA))).isEqualTo(404);
		// outro cliente, a equipe e um token inválido: 404
		assertThat(status(obter("/api/conta/termos/termos-de-uso/1", doB))).isEqualTo(404);
		assertThat(status(obter("/api/conta/termos/termos-de-uso/1", tokenDoDono()))).isEqualTo(404);
		assertThat(status(obter("/api/conta/termos/termos-de-uso/1", "token-que-nao-vale"))).isEqualTo(404);
		// token vencido do cliente que aceitou a v1: v1 dá 404, a vigente segue pública
		long agora = relogio.instant().getEpochSecond();
		String vencido = assinar(CABECALHO, "{\"sub\":\"u:" + a.usuarioId() + "\",\"v\":1,\"iat\":" + (agora - 7200) + ",\"exp\":" + (agora - 3600) + "}",
				SEGREDO);
		assertThat(status(obter("/api/conta/termos/termos-de-uso/1", vencido))).isEqualTo(404);
		assertThat(status(obter("/api/conta/termos/termos-de-uso/4", vencido))).isEqualTo(200);
		// o 404 é idêntico (status, corpo e tipo) para anônimo e para usuário autenticado, exista ou não a versão
		String corpoEsperado = texto(inexistente);
		for (String token : new String[]{null, doB}) {
			for (String caminho : new String[]{"/api/conta/termos/termos-de-uso/1", "/api/conta/termos/termos-de-uso/9", "/api/conta/termos/nao-existe/1"}) {
				var r = obter(caminho, token);
				assertThat(status(r)).as(caminho).isEqualTo(404);
				assertThat(texto(r)).as(caminho).isEqualTo(corpoEsperado);
				assertThat(r.getResponse().getContentType()).as(caminho).isEqualTo(inexistente.getResponse().getContentType());
			}
		}
		assertThat(status(obter("/api/conta/termos/termos-de-uso/4", "token-que-nao-vale"))).isEqualTo(200);
	}

	@Test
	void cac5_o_responsavel_aceita_e_a_linha_leva_documento_versao_hash_data_ip_agente_e_origem() throws Exception {
		var a = criarCliente("Clínica A", "a@exemplo.com.br");
		liberarDaTrocaDeSenha(a);
		String token = tokenDoUsuarioNoCliente(a.usuarioId());
		assertThat(corpo(obter("/api/conta/aceites", token))).isEmpty();
		var r = enviar("POST", "/api/conta/aceites", token, json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "4"),
				Map.of("documento", "privacidade", "versao", "5"))), Map.of("User-Agent", AGENTE));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var linhas = linhasNoCliente(a.clienteId(),
				"SELECT usuario_id, documento, versao, sha256, aceito_em IS NOT NULL AS tem_data, ip, agente, origem, evidencia, "
						+ "registrado_por FROM aceite ORDER BY id");
		assertThat(linhas).hasSize(2);
		assertThat(linhas.get(0)).containsEntry("usuario_id", a.usuarioId()).containsEntry("documento", "termos-de-uso").containsEntry("versao", "4")
				.containsEntry("sha256", sha256Do("termos-de-uso/4.md")).containsEntry("tem_data", true).containsEntry("agente", AGENTE)
				.containsEntry("origem", "painel").containsEntry("evidencia", null).containsEntry("registrado_por", null);
		assertThat((String) linhas.get(0).get("ip")).isNotBlank();
		var lista = corpo(obter("/api/conta/aceites", token));
		assertThat(lista).hasSize(2);
		assertThat(lista.get(0).propertyNames()).containsExactly("documento", "versao", "aceito_em", "origem");
		assertThat(lista.get(0).get("documento").asString()).isEqualTo("termos-de-uso");
		assertThat(lista.get(0).get("origem").asString()).isEqualTo("painel");
	}

	@Test
	void cac5_o_cliente_a_nao_ve_os_aceites_de_b() {
		var a = criarCliente("Clínica A", "a@exemplo.com.br");
		var b = criarCliente("Clínica B", "b@exemplo.com.br");
		liberarDaTrocaDeSenha(a);
		liberarDaTrocaDeSenha(b);
		assertThat(status(enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId()),
				json("documentos", List.of(Map.of("documento", "termo-de-risco-da-conexao", "versao", "3")))))).isEqualTo(201);
		assertThat(corpo(obter("/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId())))).hasSize(1);
		assertThat(corpo(obter("/api/conta/aceites", tokenDoUsuarioNoCliente(b.usuarioId())))).isEmpty();
		assertThat(escalarNoCliente(b.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isZero();
	}

	@Test
	void versao_nao_vigente_documento_repetido_ou_inexistente_da_422_e_nada_e_gravado() {
		var a = criarCliente("Clínica A", "a@exemplo.com.br");
		liberarDaTrocaDeSenha(a);
		String token = tokenDoUsuarioNoCliente(a.usuarioId());
		var casos = List.of(
				json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "0"))),
				json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "1"))),
				json("documentos", List.of(Map.of("documento", "nao-existe", "versao", "2"))),
				json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "4"), Map.of("documento", "termos-de-uso", "versao", "4"))),
				// um bom e um ruim: todos ou nenhum
				json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "4"), Map.of("documento", "privacidade", "versao", "9"))),
				json("documentos", List.of()),
				json("documentos", "termos-de-uso"),
				json("documentos", List.of(Map.of("documento", "termos-de-uso"))),
				json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "4", "extra", 1))),
				json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "4")), "extra", 1),
				"{}", "[]", "{nao é json");
		for (String corpo : casos) {
			assertThat(status(enviar("POST", "/api/conta/aceites", token, corpo))).as(corpo).isEqualTo(422);
		}
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isZero();
	}

	@Test
	void so_o_responsavel_aceita_e_a_equipe_nao_aceita_pelo_cliente_nesta_rota() {
		var a = criarCliente("Clínica A", "a@exemplo.com.br");
		liberarDaTrocaDeSenha(a);
		PostgresDeTeste.compartilhado().semearComoDono(a.clienteId(),
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) "
						+ "VALUES ('segundo@exemplo.com.br', 'Segundo', 'x', false, now(), now())");
		long segundo = escalarNoCliente(a.clienteId(), Long.class, "SELECT id FROM painel_usuario WHERE login = 'segundo@exemplo.com.br'");
		String corpo = json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "4")));
		var r = enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(segundo), corpo);
		assertThat(status(r)).isEqualTo(403);
		assertThat(detalhe(r)).isEqualTo("responsavel");
		r = enviar("POST", "/api/conta/aceites", tokenDaEquipe(), corpo);
		assertThat(status(r)).isEqualTo(403);
		assertThat(status(enviar("POST", "/api/conta/aceites", null, corpo))).isEqualTo(401);
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isZero();
		// o segundo usuário vê os aceites do cliente dele (só o responsável aceita; todos leem)
		assertThat(status(obter("/api/conta/aceites", tokenDoUsuarioNoCliente(segundo)))).isEqualTo(200);
	}

	@Test
	void cac5_a_equipe_registra_o_aceite_manual_com_a_evidencia_e_o_membro() {
		var a = criarCliente("Clínica A", "a@exemplo.com.br");
		var r = enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "contrato-de-servico", "versao", "4", "evidencia", "WhatsApp da Ju, 25/11 14:02"), Map.of("User-Agent", "x".repeat(400)));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var linha = linhasNoCliente(a.clienteId(),
				"SELECT usuario_id, documento, versao, origem, evidencia, registrado_por, length(agente) AS tamanho FROM aceite").getFirst();
		assertThat(linha).containsEntry("usuario_id", null).containsEntry("documento", "contrato-de-servico").containsEntry("versao", "4")
				.containsEntry("origem", "manual").containsEntry("evidencia", "WhatsApp da Ju, 25/11 14:02").containsEntry("registrado_por", 1L)
				.containsEntry("tamanho", null);
		// o cliente vê o aceite dele, com a origem
		liberarDaTrocaDeSenha(a);
		var lista = corpo(obter("/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId())));
		assertThat(lista).hasSize(1);
		assertThat(lista.get(0).get("origem").asString()).isEqualTo("manual");
	}

	@Test
	void aceite_manual_nao_grava_ip_nem_agente_da_equipe() {
		var a = criarCliente("Clínica A", "a@exemplo.com.br");
		var r = enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "contrato-de-servico", "versao", "4", "evidencia", "WhatsApp da Ju, 25/11 14:02"), Map.of("User-Agent", "agente-da-equipe"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var linha = linhasNoCliente(a.clienteId(), "SELECT ip, agente FROM aceite").getFirst();
		assertThat(linha).containsEntry("ip", null).containsEntry("agente", null);
	}

	@Test
	void aceite_manual_de_cliente_inexistente_versao_inexistente_ou_corpo_invalido() {
		var a = criarCliente("Clínica A", "a@exemplo.com.br");
		String corpo = json("documento", "contrato-de-servico", "versao", "4", "evidencia", "ok");
		assertThat(status(enviar("POST", "/api/equipe/clientes/99999/aceites", tokenDaEquipe(), corpo))).isEqualTo(404);
		assertThat(status(enviar("POST", "/api/equipe/clientes/abc/aceites", tokenDaEquipe(), corpo))).isEqualTo(422);
		assertThat(status(enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "contrato-de-servico", "versao", "7", "evidencia", "ok")))).isEqualTo(422);
		assertThat(status(enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "nao-existe", "versao", "2", "evidencia", "ok")))).isEqualTo(422);
		for (String ruim : List.of("{}", json("documento", "contrato-de-servico", "versao", "4"),
				json("documento", "contrato-de-servico", "versao", "4", "evidencia", ""),
				json("documento", "contrato-de-servico", "versao", "4", "evidencia", "x".repeat(501)),
				json("documento", "../x", "versao", "2", "evidencia", "ok"))) {
			assertThat(status(enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(), ruim))).as(ruim).isEqualTo(422);
		}
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isZero();
	}
}
