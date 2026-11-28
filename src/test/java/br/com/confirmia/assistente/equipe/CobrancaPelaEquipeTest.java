package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec A, A1, CAA.2, CAA.7, CAA.8 e CAA.9: a equipe cria a assinatura, a cortesia, a baixa manual e suspende, reativa e cancela; cada ação grava o evento e a linha na auditoria do
 * cliente e muda a situação dele pela D3. Relógio fixo; o Asaas e o webhook estão ligados mas nada aqui fala com eles.
 */
class CobrancaPelaEquipeTest extends BaseDaCobranca {

	private static final String ASSINATURA = "/assinatura";

	private String url(long cliente, String resto) {
		return "/api/equipe/clientes/" + cliente + resto;
	}

	private long eventos(long assinatura, String acao) {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ? AND acao = ?", assinatura, acao);
	}

	private long auditoria(long cliente, String rota) {
		return escalarNoCliente(cliente, Long.class, "SELECT count(*) FROM painel_auditoria WHERE rota = ? AND login = 'equipe:dono'", rota);
	}

	@Test
	void caa2_cria_a_assinatura_na_versao_vigente_com_evento_e_auditoria_e_a_segunda_da_409() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		var r = naEquipe("POST", url(c.clienteId(), ASSINATURA), json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", "2026-12-05"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		long id = corpo(r).get("assinatura_id").asLong();
		assertThat(corpo(r).get("estado").asString()).isEqualTo("teste");
		long versao = escalarNaCamada(Long.class, "SELECT id FROM equipe.preco_do_plano WHERE plano_id = 1 AND periodicidade = 'mensal'");
		assertThat(escalarNaCamada(Long.class, "SELECT preco_id FROM equipe.assinatura WHERE id = ?", id)).isEqualTo(versao);
		assertThat(eventos(id, "criacao")).isEqualTo(1);
		assertThat(auditoria(c.clienteId(), "/api/equipe/clientes/{id}/assinatura")).isEqualTo(1);
		assertThat(situacao(c.clienteId())).isEqualTo("ativo");

		assertThat(status(naEquipe("POST", url(c.clienteId(), ASSINATURA),
				json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", "2026-12-05")))).as("a segunda").isEqualTo(409);
		// o cliente da instalação nunca tem cobrança
		assertThat(status(naEquipe("POST", url(1, ASSINATURA), json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", "2026-12-05"))))
				.isEqualTo(422);
		assertThat(status(naEquipe("POST", url(99, ASSINATURA), json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", "2026-12-05"))))
				.isEqualTo(404);
	}

	@Test
	void caa2_plano_inativo_data_no_passado_e_corpo_invalido_dao_422_e_nao_gravam() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		for (String corpo : List.of(json("plano", "marcenaria-essencial", "periodicidade", "mensal", "teste_ate", "2026-12-05"),
				json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", "2026-11-19"),
				json("plano", "nao-existe", "periodicidade", "mensal", "teste_ate", "2026-12-05"),
				json("plano", "estetica-essencial", "periodicidade", "semanal", "teste_ate", "2026-12-05"),
				json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", "2026-02-30"),
				json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", ""), json("plano", "estetica-essencial", "periodicidade", "mensal"),
				json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", "2026-12-05", "extra", 1), "[]", "nao e json")) {
			assertThat(status(naEquipe("POST", url(c.clienteId(), ASSINATURA), corpo))).as(corpo).isEqualTo(422);
		}
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.assinatura")).isZero();
	}

	@Test
	void caa2_usuario_do_painel_e_sessao_de_acesso_recebem_403_master() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		liberarDaTrocaDeSenha(c);
		String doUsuario = tokenDoUsuarioNoCliente(c.usuarioId());
		var acesso = enviar("POST", "/api/equipe/clientes/" + c.clienteId() + "/acesso", tokenDaEquipe(), json("modo", "editar", "motivo", "teste de acesso"));
		String tokenDeAcesso = corpo(acesso).get("token").asString();
		for (String token : List.of(doUsuario, tokenDeAcesso)) {
			for (String[] rota : List.of(new String[]{"GET", "/api/equipe/planos"}, new String[]{"GET", url(c.clienteId(), "/cobranca")},
					new String[]{"POST", url(c.clienteId(), ASSINATURA)}, new String[]{"POST", url(c.clienteId(), "/assinatura/suspender")},
					new String[]{"GET", "/api/equipe/cobranca/previa"})) {
				var r = enviar(rota[0], rota[1], token, rota[0].equals("POST") ? json("motivo", "abc") : null);
				assertThat(status(r)).as(rota[0] + " " + rota[1]).isEqualTo(403);
				assertThat(detalhe(r)).isEqualTo("master");
			}
		}
		assertThat(status(obter("/api/equipe/planos", null))).isEqualTo(401);
	}

	@Test
	void caa7_cortesia_com_motivo_e_fim_tira_o_atraso_e_encerrar_recalcula_na_hora() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-25");
		hoje(2026, 12, 3);
		// o teste acabou ha 8 dias: a regua suspende
		assertThat(naEquipe("POST", "/api/equipe/cobranca/previa", null).getResponse().getStatus()).isEqualTo(405);
		var previa = corpo(obter("/api/equipe/cobranca/previa", tokenDaEquipe()));
		assertThat(previa).hasSize(1);
		assertThat(previa.get(0).get("para").asString()).isEqualTo("suspensa");
		assertThat(previa.get(0).get("dias_de_atraso").asInt()).isEqualTo(8);

		var curta = naEquipe("POST", url(c.clienteId(), "/assinatura/condicoes"), json("tipo", "cortesia", "motivo", "ab", "fim", "2026-12-31"));
		assertThat(status(curta)).as("motivo com 2 caracteres").isEqualTo(422);
		assertThat(
				status(naEquipe("POST", url(c.clienteId(), "/assinatura/condicoes"), json("tipo", "cortesia", "motivo", "x".repeat(501), "fim", "2026-12-31"))))
				.isEqualTo(422);
		var r = naEquipe("POST", url(c.clienteId(), "/assinatura/condicoes"),
				json("tipo", "cortesia", "motivo", "parceria com a clínica", "fim", "2026-12-31"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("cortesias_no_mes").asInt()).isEqualTo(1);
		assertThat(escalarNaCamada(Boolean.class, "SELECT cortesia FROM equipe.assinatura WHERE id = ?", id)).as("o espelho").isTrue();
		assertThat(corpo(obter("/api/equipe/cobranca/previa", tokenDaEquipe()))).as("sem atraso durante a cortesia").isEmpty();

		long condicao = corpo(r).get("condicao").get("id").asLong();
		var encerrada = naEquipe("POST", url(c.clienteId(), "/assinatura/condicoes/" + condicao + "/encerrar"), json("motivo", "acabou o combinado"));
		assertThat(status(encerrada)).isEqualTo(200);
		assertThat(escalarNaCamada(Boolean.class, "SELECT cortesia FROM equipe.assinatura WHERE id = ?", id)).isFalse();
		assertThat(status(naEquipe("POST", url(c.clienteId(), "/assinatura/condicoes/" + condicao + "/encerrar"), json("motivo", "de novo")))).isEqualTo(409);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.condicao_comercial WHERE id = ? AND encerrada_em IS NOT NULL", condicao))
				.as("a linha continua lá")
				.isEqualTo(1);
	}

	@Test
	void caa7_a_quarta_cortesia_do_mes_tambem_e_aceita_so_avisa() {
		for (int i = 1; i <= 4; i++) {
			var c = clienteComConta("Clínica " + i, "c" + i + "@exemplo.com.br");
			assinar(c.clienteId(), "2026-11-25");
			var r = naEquipe("POST", url(c.clienteId(), "/assinatura/condicoes"), json("tipo", "cortesia", "motivo", "cortesia " + i, "fim", "2026-12-31"));
			assertThat(status(r)).isEqualTo(201);
			assertThat(corpo(r).get("cortesias_no_mes").asInt()).isEqualTo(i);
		}
	}

	@Test
	void caa7_no_dia_seguinte_ao_fim_a_regua_trata_a_cortesia_como_vencida_sem_ninguem_encerrar() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		assertThat(status(naEquipe("POST", url(c.clienteId(), "/assinatura/condicoes"), json("tipo", "cortesia", "motivo", "ate dia 25", "fim", "2026-11-25"))))
				.isEqualTo(201);
		hoje(2026, 11, 25);
		assertThat(voltaDaRegua().mudancas()).as("o teste acabou, mas a cortesia vigente não atrasa: só passa de teste a ativa").isEqualTo(1);
		assertThat(estadoDaAssinatura(id)).isEqualTo("ativa");
		hoje(2026, 11, 26);
		assertThat(voltaDaRegua().mudancas()).as("o 1º dia de atraso").isEqualTo(1);
		assertThat(estadoDaAssinatura(id)).isEqualTo("atrasada");
		assertThat(escalarNaCamada(Boolean.class, "SELECT cortesia FROM equipe.assinatura WHERE id = ?", id)).isFalse();
	}

	@Test
	void caa8_baixa_manual_grava_pagamento_manual_pago_com_motivo_membro_e_auditoria() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-25");
		var r = naEquipe("POST", url(c.clienteId(), "/pagamentos/manual"),
				json("valor_centavos", 29_700, "vencimento", "2026-11-25", "pago_em", "2026-11-24", "motivo", "Pix direto na conta"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var linha = linhasNaCamada("SELECT forma, estado, valor_centavos, baixa_manual_motivo, baixa_manual_por FROM equipe.pagamento WHERE assinatura_id = ?",
				id).get(0);
		assertThat(linha).containsEntry("forma", "manual").containsEntry("estado", "pago").containsEntry("valor_centavos", 29_700L)
				.containsEntry("baixa_manual_motivo", "Pix direto na conta").containsEntry("baixa_manual_por", 1L);
		assertThat(auditoria(c.clienteId(), "/api/equipe/clientes/{id}/pagamentos/manual")).isEqualTo(1);
		for (Object valor : List.of(0, -1, "29700", 1.5, "1e3")) {
			var ruim = naEquipe("POST", url(c.clienteId(), "/pagamentos/manual"),
					json("valor_centavos", valor, "vencimento", "2026-11-25", "pago_em", "2026-11-24", "motivo", "Pix direto"));
			assertThat(status(ruim)).as("valor " + valor).isEqualTo(422);
		}
		assertThat(status(naEquipe("POST", url(c.clienteId(), "/pagamentos/manual"),
				json("valor_centavos", 100, "vencimento", "2026-11-25", "pago_em", "2026-11-24", "motivo", "  ")))).isEqualTo(422);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.pagamento")).isEqualTo(1);
	}

	@Test
	void caa9_suspender_reativar_e_cancelar_mudam_a_assinatura_e_o_cliente_e_estado_que_nao_permite_da_409() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-25");
		assertThat(status(naEquipe("POST", url(c.clienteId(), "/assinatura/reativar"), json("motivo", "sem suspensao")))).isEqualTo(409);
		var suspensa = naEquipe("POST", url(c.clienteId(), "/assinatura/suspender"), json("motivo", "pedido do cliente"));
		assertThat(status(suspensa)).as(texto(suspensa)).isEqualTo(200);
		assertThat(corpo(suspensa).get("estado").asString()).isEqualTo("suspensa");
		assertThat(situacao(c.clienteId())).isEqualTo("suspenso");
		assertThat(escalarNaCamada(String.class, "SELECT suspensa_por FROM equipe.assinatura WHERE id = ?", id)).isEqualTo("equipe");
		assertThat(status(naEquipe("POST", url(c.clienteId(), "/assinatura/suspender"), json("motivo", "de novo")))).isEqualTo(409);
		hoje(2027, 3, 1);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).as("a regua não reativa a suspensão da equipe").isEqualTo("suspensa");
		hoje(2026, 11, 20);
		assertThat(status(naEquipe("POST", url(c.clienteId(), "/assinatura/reativar"), json("motivo", "voltou")))).isEqualTo(200);
		assertThat(situacao(c.clienteId())).isEqualTo("ativo");
		assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
		assertThat(eventos(id, "suspensao")).isEqualTo(1);
		assertThat(eventos(id, "reativacao")).isEqualTo(1);
		assertThat(auditoria(c.clienteId(), "/api/equipe/clientes/{id}/assinatura/suspender")).as("só a suspensão que valeu; o 409 não grava").isEqualTo(1);

		var agora = naEquipe("POST", url(c.clienteId(), "/assinatura/cancelar"), json("motivo", "pediu para sair", "quando", "agora"));
		assertThat(status(agora)).as(texto(agora)).isEqualTo(200);
		assertThat(corpo(agora).get("estado").asString()).isEqualTo("cancelada");
		assertThat(situacao(c.clienteId())).as("cancelada fica suspenso, nunca encerrado").isEqualTo("suspenso");
		assertThat(status(naEquipe("POST", url(c.clienteId(), "/assinatura/cancelar"), json("motivo", "de novo", "quando", "agora")))).isEqualTo(409);
	}

	@Test
	void caa9_cancelar_no_fim_do_periodo_segue_ate_cancelar_em_e_a_regua_cancela_nesse_dia() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-25");
		var r = naEquipe("POST", url(c.clienteId(), "/assinatura/cancelar"), json("motivo", "no fim do periodo", "quando", "fim_do_periodo"));
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("estado").asString()).isEqualTo("teste");
		assertThat(corpo(r).get("cancelar_em").asString()).isEqualTo("2026-11-25");
		assertThat(situacao(c.clienteId())).isEqualTo("ativo");
		hoje(2026, 11, 24);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
		hoje(2026, 11, 25);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(id)).isEqualTo("cancelada");
		assertThat(situacao(c.clienteId())).isEqualTo("suspenso");
		assertThat(escalarNaCamada(String.class, "SELECT cancelamento_motivo FROM equipe.assinatura WHERE id = ?", id))
				.as("o motivo dado pela equipe não é trocado pelo automático")
				.isEqualTo("no fim do periodo");
	}

	@Test
	void a_ficha_da_equipe_traz_assinatura_condicoes_cobrancas_e_eventos() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assertThat(corpo(obter(url(c.clienteId(), "/cobranca"), tokenDaEquipe())).get("assinatura").isNull()).isTrue();
		assertThat(status(obter(url(99, "/cobranca"), tokenDaEquipe()))).isEqualTo(404);
		long id = assinar(c.clienteId(), "2026-12-25");
		var ficha = corpo(obter(url(c.clienteId(), "/cobranca"), tokenDaEquipe()));
		assertThat(ficha.get("assinatura").get("id").asLong()).isEqualTo(id);
		assertThat(ficha.get("assinatura").get("valor_hoje_centavos").asLong()).isEqualTo(MENSAL);
		assertThat(ficha.get("assinatura").get("proximo_vencimento").asString()).isEqualTo("2026-12-25");
		assertThat(ficha.get("eventos")).isNotEmpty();
		assertThat(ficha.propertyNames()).contains("assinatura", "condicoes", "pagamentos", "eventos");
		Map<String, Object> vazio = Map.of();
		assertThat(vazio).isEmpty();
	}
}
