package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da AG5 por HTTP: textos da confirmação e do lembrete (validação 422 e nunca 500, valor guardado igual ao devolvido) e o relatório de faltas (borda dos 12 meses, falta desfeita, compromisso
 * de outro cliente, papel sem a função, agenda desligada). Dados sintéticos; Evolution e Anthropic só as falsas.
 */
class QaFaltasEConfiguracaoDaAg5Test extends BaseDoCalendario {

	private static String json(String texto) {
		var sb = new StringBuilder("\"");
		for (char c : texto.toCharArray()) {
			switch (c) {
				case '"' -> sb.append("\\\"");
				case '\\' -> sb.append("\\\\");
				case '\n' -> sb.append("\\n");
				case '\t' -> sb.append("\\t");
				default -> {
					if (c < 0x20) {
						sb.append(String.format("\\u%04x", (int) c));
					}
					else {
						sb.append(c);
					}
				}
			}
		}
		return sb.append('"').toString();
	}

	private String configuracao(String campo) {
		var r = get(responsavel, "/configuracao");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var no = corpo(r).get("agenda").get(campo);
		return no == null || no.isNull() ? null : no.asString();
	}

	private int salvar(String campo, String valorJson) {
		return status(pedirFora("PUT", B + "/configuracao", responsavel, "{\"" + campo + "\":" + valorJson + "}"));
	}

	// --- CAG5.9: textos ---

	@Test
	void qa_cag5_9_texto_invalido_e_422_com_a_mensagem_no_campo_e_nunca_500_nem_grava() {
		List<String> ruins = List.of("{dia} só", "só {hora}", "sem chaves nenhumas", "{dia} {hora} {telefone}", "{dia} {hora} {Nome}", "{dia} {hora} {}",
				"{dia} {hora} { nome}",
				"{dia} {hora} {nome", "{dia} {hora} nome}", "{dia} {hora} {{nome}}", "{dia}{dia}", "{dia} {hora} " + "x".repeat(300),
				"{dia}{hora}" + "😀".repeat(290));
		for (String ruim : ruins) {
			for (String campo : List.of("texto_confirmacao", "texto_lembrete")) {
				var r = pedirFora("PUT", B + "/configuracao", responsavel, "{\"" + campo + "\":" + json(ruim) + "}");
				assertThat(status(r)).as(campo + " = " + ruim + " -> " + texto(r)).isEqualTo(422);
				assertThat(texto(r)).as("a mensagem no campo " + campo).contains(campo);
			}
		}
		assertThat(configuracao("texto_confirmacao")).as("nada foi gravado").isNull();
		assertThat(configuracao("texto_lembrete")).isNull();
	}

	@Test
	void qa_cag5_9_texto_valido_com_unicode_emoji_e_so_variaveis_volta_igual_e_aparado() {
		assertThat(salvar("texto_confirmacao", json("  🌸 {nome}, {servico} {dia} às {hora}! ✅ مرحبا 你好  "))).isEqualTo(200);
		assertThat(configuracao("texto_confirmacao")).isEqualTo("🌸 {nome}, {servico} {dia} às {hora}! ✅ مرحبا 你好");
		assertThat(salvar("texto_lembrete", json("{dia}{hora}"))).isEqualTo(200);
		assertThat(configuracao("texto_lembrete")).isEqualTo("{dia}{hora}");
		// 300 pontos de código com emojis de 4 bytes: cabe; 301 não
		assertThat(salvar("texto_confirmacao", json("{dia}{hora}" + "😀".repeat(289)))).isEqualTo(200);
		assertThat(salvar("texto_confirmacao", json("{dia}{hora}" + "😀".repeat(290)))).isEqualTo(422);
		// null e só espaços voltam ao padrão
		assertThat(salvar("texto_confirmacao", "null")).isEqualTo(200);
		assertThat(configuracao("texto_confirmacao")).isNull();
		assertThat(salvar("texto_lembrete", json("   "))).isEqualTo(200);
		assertThat(configuracao("texto_lembrete")).isNull();
	}

	@Test
	void qa_cag5_9_tipo_errado_corpo_enorme_e_nulo_embutido_nunca_dao_500() {
		for (String valor : List.of("123", "true", "[]", "{}", "[\"{dia}{hora}\"]", "1.5")) {
			assertThat(status(pedirFora("PUT", B + "/configuracao", responsavel, "{\"texto_confirmacao\":" + valor + "}"))).as(valor).isBetween(400, 499);
		}
		assertThat(salvar("texto_confirmacao", json("{dia}{hora}" + (char) 0 + "x"))).as("NUL embutido").isBetween(400, 499);
		assertThat(salvar("texto_lembrete", json("z".repeat(2_000_000)))).isBetween(400, 499);
	}

	@Test
	void qa_cag5_9_surrogate_solto_no_texto_nunca_da_500_e_nunca_grava_surrogate() {
		// o escape de um surrogate sozinho é um JSON válido para o parser, mas o Postgres recusa o byte: a rota responde 4xx ou sanitiza, nunca 500
		String barra = "\\";
		var r = pedirFora("PUT", B + "/configuracao", responsavel, "{\"texto_confirmacao\":\"" + barra + "ud800 {dia} {hora}\"}");
		assertThat(status(r)).as(texto(r)).isLessThan(500);
		var l = pedirFora("PUT", B + "/configuracao", responsavel, "{\"texto_lembrete\":\"{dia} {hora} " + barra + "udc00\"}");
		assertThat(status(l)).as(texto(l)).isLessThan(500);
		for (String campo : List.of("texto_confirmacao", "texto_lembrete")) {
			String guardado = configuracao(campo);
			if (guardado != null) {
				boolean solto = false;
				for (int i = 0; i < guardado.length(); i++) {
					char ch = guardado.charAt(i);
					if (Character.isHighSurrogate(ch) && i + 1 < guardado.length() && Character.isLowSurrogate(guardado.charAt(i + 1))) {
						i++;
					}
					else if (Character.isSurrogate(ch)) {
						solto = true;
					}
				}
				assertThat(solto).as("surrogate solto guardado em " + campo).isFalse();
			}
		}
	}

	@Test
	void qa_cag5_9_aviso_sem_confirmacao_hora_invalida_e_422() {
		for (String ruim : List.of("\"25:00\"", "\"8:30\"", "\"08:60\"", "\"abc\"", "\"\"", "\"08:30:00\"", "\"24:00\"", "\"07:59\"", "\"20:00\"",
				"\"23:59\"")) {
			assertThat(salvar("aviso_sem_confirmacao_hora", ruim)).as(ruim).isEqualTo(422);
		}
		assertThat(salvar("aviso_sem_confirmacao_hora", "\"19:59\"")).as("a hora do aviso cabe na janela de envio, 08:00 a 20:00").isEqualTo(200);
		assertThat(configuracao("aviso_sem_confirmacao_hora")).isEqualTo("19:59");
		assertThat(salvar("aviso_sem_confirmacao_hora", "\"08:30\"")).isEqualTo(200);
	}

	@Test
	void qa_cag5_9_papel_sem_editar_a_configuracao_nao_muda_o_texto() {
		var r = pedirFora("PUT", B + "/configuracao", soVer, "{\"texto_confirmacao\":" + json("{dia} {hora}") + "}");
		assertThat(status(r)).isEqualTo(403);
		var s = pedirFora("PUT", B + "/configuracao", recepcao, "{\"texto_confirmacao\":" + json("{dia} {hora}") + "}");
		assertThat(status(s)).as("a recepção tem agenda editar mas não cliente_config").isEqualTo(403);
		assertThat(status(pedirFora("PUT", B + "/configuracao", null, "{}"))).isEqualTo(401);
		assertThat(configuracao("texto_confirmacao")).isNull();
	}

	// --- CAG5.10: faltas ---

	private long inserir(String conversa, String nome, String inicioLocal, String situacao) {
		var ini = LocalDateTime.parse(inicioLocal).atZone(SP).toInstant();
		comoSuperusuarioExecutar(
				"INSERT INTO agenda_compromisso (tenant_id, agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (2, "
						+ agendaId + ", " + limpeza + ", " + conversa + ", '" + nome + "', '" + ini + "', '" + ini.plusSeconds(3600) + "', '" + situacao
						+ "', 'painel', now(), now())");
		return Long.parseLong(comoSuperusuario("SELECT max(id) FROM agenda_compromisso WHERE tenant_id = 2"));
	}

	/** Um compromisso futuro da conversa: é por ele que a lista da conversa devolve o contador do cartão. */
	private void marcarFuturoDa(long conversa) {
		var r = post(recepcao, "/compromissos",
				"{\"servico_id\":" + limpeza + ",\"inicio\":\"2026-10-20T10:00\",\"recursos\":{},\"contato\":{\"nome\":\"Ana\",\"conversa_id\":"
						+ conversa + "},\"observacao\":\"\",\"encaixe\":false}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
	}

	private int faltasDoCartao(long conversa) {
		var r = get(soVer, "/compromissos?conversa_id=" + conversa);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var lista = corpo(r);
		assertThat(lista).isNotEmpty();
		return lista.get(0).get("contato").get("faltas_12_meses").asInt();
	}

	@Test
	void qa_cag5_10_borda_dos_12_meses_exatamente_365_dias_conta_e_um_segundo_antes_nao() {
		irPara(LocalDateTime.of(2026, 10, 15, 14, 30));
		long ana = conversa(JID_ANA, "Ana");
		String c = Long.toString(ana);
		marcarFuturoDa(ana);
		inserir(c, "Ana", "2025-10-15T14:30:00", "faltou");
		assertThat(faltasDoCartao(ana)).as("a falta exatamente 12 meses (365 dias) atrás, às 14:30 de hoje, conta").isEqualTo(1);
		inserir(c, "Ana", "2025-10-15T14:29:59", "faltou");
		assertThat(faltasDoCartao(ana)).as("um segundo antes da borda não conta").isEqualTo(1);
		inserir(c, "Ana", "2025-10-15T14:30:01", "faltou");
		assertThat(faltasDoCartao(ana)).isEqualTo(2);
	}

	@Test
	void qa_cag5_10_falta_desfeita_sai_da_contagem_e_do_relatorio() {
		irPara(LocalDateTime.of(2026, 10, 15, 14, 30));
		long ana = conversa(JID_ANA, "Ana");
		marcarFuturoDa(ana);
		long antigo = inserir(Long.toString(ana), "Ana", "2026-10-08T10:00:00", "marcado");
		var falta = post(recepcao, "/compromissos/" + antigo + "/falta", null);
		assertThat(status(falta)).as(texto(falta)).isEqualTo(200);
		assertThat(faltasDoCartao(ana)).isEqualTo(1);
		var relatorio = corpo(get(soVer, "/faltas?de=2026-10-01&ate=2026-10-15"));
		assertThat(relatorio.get("faltas").asInt()).isEqualTo(1);
		var desfeita = post(recepcao, "/compromissos/" + antigo + "/atendido", null);
		assertThat(status(desfeita)).as(texto(desfeita)).isEqualTo(200);
		assertThat(faltasDoCartao(ana)).as("falta desfeita não conta no cartão").isZero();
		relatorio = corpo(get(soVer, "/faltas?de=2026-10-01&ate=2026-10-15"));
		assertThat(relatorio.get("faltas").asInt()).isZero();
		assertThat(relatorio.get("atendidos").asInt()).isEqualTo(1);
		assertThat(relatorio.get("taxa").asDouble()).isZero();
	}

	@Test
	void qa_cag5_10_periodo_sem_nada_taxa_zero_e_nunca_divisao_por_zero() {
		irPara(LocalDateTime.of(2026, 10, 15, 14, 30));
		var r = get(soVer, "/faltas?de=2026-01-01&ate=2026-01-01");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var j = corpo(r);
		assertThat(j.get("total").asInt()).isZero();
		assertThat(j.get("taxa").asDouble()).isZero();
		assertThat(j.get("por_servico")).isEmpty();
		// só "sem registro": a taxa continua zero
		inserir("NULL", "Sem", "2026-10-10T10:00:00", "marcado");
		j = corpo(get(soVer, "/faltas?de=2026-10-01&ate=2026-10-15"));
		assertThat(j.get("sem_registro").asInt()).isEqualTo(1);
		assertThat(j.get("taxa").asDouble()).isZero();
	}

	@Test
	void qa_cag5_10_periodo_malformado_ou_enorme_e_422_nunca_500() {
		irPara(LocalDateTime.of(2026, 10, 15, 14, 30));
		for (String q : List.of("", "?de=2026-10-01", "?ate=2026-10-01", "?de=2026-13-01&ate=2026-10-15", "?de=2026-02-30&ate=2026-10-15", "?de=&ate=",
				"?de=2026-10-15&ate=2026-10-14", "?de=0000-01-01&ate=9999-12-31", "?de=%F0%9F%98%80&ate=2026-10-15", "?de=2025-10-01&ate=2026-10-15")) {
			var r = get(soVer, "/faltas" + q);
			assertThat(status(r)).as(q + " -> " + texto(r)).isBetween(400, 499);
		}
		assertThat(status(get(soVer, "/faltas?de=2025-10-15&ate=2026-10-15"))).as("365 dias de diferença").isEqualTo(200);
		assertThat(status(get(soVer, "/faltas?de=2025-10-14&ate=2026-10-15"))).as("366 dias de diferença").isEqualTo(200);
		assertThat(status(get(soVer, "/faltas?de=2025-10-13&ate=2026-10-15"))).as("367 dias de diferença").isEqualTo(422);
	}

	@Test
	void qa_cag5_10_papel_sem_a_funcao_e_403_sem_token_e_401_e_o_de_so_ver_le() {
		irPara(LocalDateTime.of(2026, 10, 15, 14, 30));
		assertThat(status(get(semFuncao, "/faltas?de=2026-10-01&ate=2026-10-15"))).isEqualTo(403);
		assertThat(status(pedirFora("GET", B + "/faltas?de=2026-10-01&ate=2026-10-15", null, null))).isEqualTo(401);
		assertThat(status(pedirFora("GET", B + "/faltas?de=2026-10-01&ate=2026-10-15", "token.invalido.x", null))).isEqualTo(401);
		assertThat(status(get(soVer, "/faltas?de=2026-10-01&ate=2026-10-15"))).isEqualTo(200);
		assertThat(status(pedirFora("POST", B + "/faltas?de=2026-10-01&ate=2026-10-15", responsavel, "{}"))).isBetween(404, 405);
	}

	@Test
	void qa_cag5_10_o_relatorio_nao_conta_compromissos_de_outro_cliente_e_o_outro_cliente_sem_a_funcao_recebe_404() {
		irPara(LocalDateTime.of(2026, 10, 15, 14, 30));
		inserir("NULL", "Minha", "2026-10-08T10:00:00", "faltou");
		criarCliente(3, "Clinica Sintetica C", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(3,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (301, 'atend-c3-301', 'C', '5500000000301', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (301, 'ia_primeiro', '" + HORARIO
						+ "', 'America/Sao_Paulo', now())",
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (390, 'resp.c', 'resp.c', 'x', false, now(), now())",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (390, 'agenda', 'editar')");
		String deC = tokenDoUsuario(390);
		assertThat(status(pedirFora("GET", B + "/faltas?de=2026-10-01&ate=2026-10-15", deC, null))).as("cliente 3 sem a função extra ligada: o portão fecha")
				.isEqualTo(404);
		// com a função ligada e uma agenda própria, o cliente 3 vê só o dele
		var liga = pedirFora("PUT", "/api/equipe/clientes/3/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"teste da agenda\"}");
		assertThat(status(liga)).as(texto(liga)).isEqualTo(200);
		assertThat(status(get(deC, ""))).isEqualTo(200);
		var antes = corpo(get(deC, "/faltas?de=2026-10-01&ate=2026-10-15"));
		assertThat(antes.get("total").asInt()).as("o cliente 3 não vê o compromisso do 2").isZero();
		var meu = corpo(get(soVer, "/faltas?de=2026-10-01&ate=2026-10-15"));
		assertThat(meu.get("faltas").asInt()).isEqualTo(1);
		assertThat(meu.get("total").asInt()).isEqualTo(1);
		// e o do 3 não vaza para o 2
		var agendaC = comoSuperusuario("SELECT id FROM agenda WHERE tenant_id = 3");
		comoSuperusuarioExecutar(
				"INSERT INTO agenda_compromisso (tenant_id, agenda_id, servico_id, titulo, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (3, "
						+ agendaC + ", NULL, 'Livre', 'Dele', '2026-10-09T13:00:00Z', '2026-10-09T14:00:00Z', 'faltou', 'painel', now(), now())");
		meu = corpo(get(soVer, "/faltas?de=2026-10-01&ate=2026-10-15"));
		assertThat(meu.get("faltas").asInt()).as("a falta do cliente 3 não entra no relatório do 2").isEqualTo(1);
		assertThat(corpo(get(deC, "/faltas?de=2026-10-01&ate=2026-10-15")).get("faltas").asInt()).isEqualTo(1);
	}

	@Test
	void qa_cag5_10_com_a_funcao_da_agenda_desligada_a_rota_de_faltas_e_404_para_todos() {
		irPara(LocalDateTime.of(2026, 10, 15, 14, 30));
		var r = pedirFora("PUT", "/api/equipe/clientes/2/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":false,\"motivo\":\"desligar para o teste\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(status(get(responsavel, "/faltas?de=2026-10-01&ate=2026-10-15"))).isEqualTo(404);
		assertThat(status(get(soVer, "/faltas?de=2026-10-01&ate=2026-10-15"))).isEqualTo(404);
	}
}
