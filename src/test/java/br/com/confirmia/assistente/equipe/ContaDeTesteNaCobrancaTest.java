package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;
import tools.jackson.databind.JsonNode;

/**
 * Spec X, lote 6 (X20; CAX20.3, CAX20.5, CAX20.6 e CAX20.7): a conta marcada como teste não vence: a régua não a atrasa, suspende nem cancela, a previa não a lista, o cliente lê a cobrança sem
 * fim de teste, atraso nem suspensão e sem a marca, e a equipe não recebe aviso de fim de teste. A conta comum, ao lado, segue as regras de sempre. Dados sintéticos, sem rede.
 */
class ContaDeTesteNaCobrancaTest extends BaseDaCobranca {

	private static String rota(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/conta-de-teste";
	}

	private void marcar(long cliente, boolean valor) {
		var r = naEquipe("PUT", rota(cliente), json("conta_de_teste", valor, "motivo", "conta de demonstração"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	private String tokenDoResponsavel(ClienteCriado c) {
		liberarDaTrocaDeSenha(c);
		return tokenDoUsuarioNoCliente(c.usuarioId());
	}

	@Test
	void cax20_5_o_teste_vencido_com_dias_de_atraso_nao_atrasa_nem_suspende_a_conta_marcada() {
		var marcada = clienteComConta("Clínica Marcada", "marcada@exemplo.com.br");
		var comum = clienteComConta("Clínica Comum", "comum@exemplo.com.br");
		long assinaturaMarcada = assinar(marcada.clienteId(), "2026-11-25");
		long assinaturaComum = assinar(comum.clienteId(), "2026-11-25");
		marcar(marcada.clienteId(), true);

		// 60 dias depois do fim do teste, sem nenhuma cobrança paga: a conta comum já foi suspensa e cancelada pela régua; a marcada segue em teste
		hoje(2027, 1, 24);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(assinaturaMarcada)).isEqualTo("teste");
		assertThat(situacao(marcada.clienteId())).isEqualTo("ativo");
		assertThat(estadoDaAssinatura(assinaturaComum)).isIn("suspensa", "cancelada");
		assertThat(situacao(comum.clienteId())).isNotEqualTo("ativo");
		assertThat(corpo(obter("/api/equipe/cobranca/previa", tokenDaEquipe())).toString()).doesNotContain("\"cliente_id\":" + marcada.clienteId() + ",");

		var cobranca = corpo(obter("/api/equipe/clientes/" + marcada.clienteId() + "/cobranca", tokenDaEquipe())).get("assinatura");
		assertThat(cobranca.get("conta_de_teste").asBoolean()).isTrue();
		assertThat(cobranca.get("estado_calculado").asString()).isEqualTo("teste");
		assertThat(cobranca.get("dias_de_atraso").asInt()).isZero();
	}

	@Test
	void cax20_5_cancelada_ou_suspensa_pela_equipe_continua_assim_mesmo_marcada() {
		var c = clienteComConta("Clínica Marcada", "marcada@exemplo.com.br");
		assinar(c.clienteId(), "2026-11-25");
		marcar(c.clienteId(), true);
		var suspensa = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/suspender", json("motivo", "a pedido do cliente"));
		assertThat(status(suspensa)).as(texto(suspensa)).isEqualTo(200);
		hoje(2026, 12, 5);
		voltaDaRegua();
		assertThat(corpo(obter("/api/equipe/clientes/" + c.clienteId() + "/cobranca", tokenDaEquipe())).get("assinatura").get("estado").asString())
				.isEqualTo("suspensa");
		assertThat(situacao(c.clienteId())).isEqualTo("suspenso");
	}

	@Test
	void cax20_3_o_cliente_le_a_cobranca_sem_fim_de_teste_atraso_suspensao_nem_a_marca() {
		var c = clienteComConta("Clínica Marcada", "marcada@exemplo.com.br");
		assinar(c.clienteId(), "2026-11-25");
		var token = tokenDoResponsavel(c);
		var antes = corpo(obter("/api/conta/cobranca", token));
		assertThat(antes.get("estado").asString()).isEqualTo("teste");
		assertThat(antes.get("teste_ate").asString()).isEqualTo("2026-11-25");

		marcar(c.clienteId(), true);
		hoje(2027, 1, 24);
		voltaDaRegua();
		// o relógio andou dois meses: o token do início já venceu
		var resposta = obter("/api/conta/cobranca", tokenDoUsuarioNoCliente(c.usuarioId()));
		JsonNode depois = corpo(resposta);
		assertThat(depois.get("estado").asString()).isEqualTo("teste");
		assertThat(depois.get("teste_ate").isNull()).isTrue();
		assertThat(depois.get("dias_de_atraso").asInt()).isZero();
		assertThat(depois.get("suspensao_em").isNull()).isTrue();
		assertThat(texto(resposta)).doesNotContain("conta_de_teste").doesNotContainIgnoringCase("conta de teste").doesNotContain("demonstração");
		// o cliente não vê a marca em nenhuma outra leitura dele
		var tokenAtual = tokenDoUsuarioNoCliente(c.usuarioId());
		for (var rota : java.util.List.of("/api/cliente/painel", "/api/conta/situacao", "/api/conta/config", "/api/conta/dados-cadastrais",
				"/api/conta/ativacao",
				"/api/conta/aceites", "/api/conta/termos")) {
			var lida = obter(rota, tokenAtual);
			assertThat(status(lida)).as(rota).isLessThan(500);
			assertThat(texto(lida)).as(rota).doesNotContain("conta_de_teste").doesNotContainIgnoringCase("conta de teste").doesNotContain("demonstração");
		}
	}

	@Test
	void cax20_6_marcar_uma_conta_que_a_regua_ja_suspendeu_a_devolve_a_teste_e_ativo_na_hora() {
		var c = clienteComConta("Clínica Suspensa", "suspensa@exemplo.com.br");
		long assinatura = assinar(c.clienteId(), "2026-11-25");
		// 9 dias depois do fim do teste, sem cobrança paga: a régua suspende
		hoje(2026, 12, 4);
		voltaDaRegua();
		assertThat(estadoDaAssinatura(assinatura)).isEqualTo("suspensa");
		assertThat(situacao(c.clienteId())).isEqualTo("suspenso");

		marcar(c.clienteId(), true);
		assertThat(estadoDaAssinatura(assinatura)).isEqualTo("teste");
		assertThat(situacao(c.clienteId())).as("sem esperar a volta da régua").isEqualTo("ativo");

		marcar(c.clienteId(), false);
		assertThat(estadoDaAssinatura(assinatura)).as("sem a marca, o teste vencido volta a valer").isNotEqualTo("teste");
	}

	@Test
	void cax20_7_a_equipe_nao_recebe_aviso_de_fim_de_teste_da_conta_marcada_e_da_comum_recebe() {
		var marcada = clienteComConta("Clínica Marcada", "marcada@exemplo.com.br");
		var comum = clienteComConta("Clínica Comum", "comum@exemplo.com.br");
		long assinaturaMarcada = assinar(marcada.clienteId(), "2026-11-22");
		long assinaturaComum = assinar(comum.clienteId(), "2026-11-22");
		marcar(marcada.clienteId(), true);

		// hoje é 20/11: faltam 2 dias, dentro dos 3 do aviso
		voltaDaRegua();
		assertThat(avisosDeFimDeTeste(assinaturaMarcada)).isZero();
		assertThat(avisosDeFimDeTeste(assinaturaComum)).as("a conta comum continua sendo avisada").isEqualTo(1);
	}

	private long avisosDeFimDeTeste(long assinatura) {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE assinatura_id = ? AND acao = 'aviso_fim_do_teste'",
				assinatura);
	}
}
