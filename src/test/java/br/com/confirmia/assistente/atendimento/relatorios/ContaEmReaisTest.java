package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CAR.14 e CAR.15 (spec R, R3, D7): a conta em reais (avaliações marcadas e pré-agendadas × o valor médio da clínica) só no relatório do dia 20 e na prévia, o valor usado
 * fica guardado no emitido, e sem o valor (ou sem a spec V) o bloco vem {@code null} com o motivo. Os dados são sintéticos.
 */
@TestPropertySource(properties = {"assistente.relatorios.conta-em-reais.ativo=true", "assistente.proximo-passo.ativo=true"})
class ContaEmReaisTest extends BaseDosRelatorios {

	private static final String PREVIA = "/api/cliente/relatorios/previa?desde=2026-09-20&ate=2026-10-09";

	@Autowired
	private MarcosDoRelatorio marcos;
	private String gestaoB;

	@BeforeEach
	void cenario() {
		gestaoB = usuarioDoCliente(2, USUARIO_GESTAO_B, "gestao.b", gestao());
		numeroDoCliente(2, 201, "atend-b1");
		// 4 marcados e 3 pré-agendados dentro do período do dia 20 (20/09 a 09/10); uma conversa fora do horário (20:00)
		for (int i = 0; i < 7; i++) {
			conversaComResposta(2, 211 + i, 201, "2026-09-25T" + (i == 0 ? "20" : "10") + ":00:00", 1, "oi");
			proximoPasso(211 + i, i < 4 ? "marcado" : "pre_agendado", "2026-09-26T11:00:00");
		}
		// um cancelado e um criado depois do período: não contam
		conversaComResposta(2, 230, 201, "2026-09-25T10:00:00", 1, "oi");
		proximoPasso(230, "cancelado", "2026-09-26T11:00:00");
		conversaComResposta(2, 231, 201, "2026-10-12T10:00:00", 1, "oi");
		proximoPasso(231, "marcado", "2026-10-12T11:00:00");
		aprovadoEm(2, "2026-09-20 10:00:00-03");
	}

	private static void proximoPasso(long conversa, String situacao, String criadoEm) {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) VALUES ("
						+ conversa + ", 201, 'wa-" + conversa + "', 'Contato Sintetico', 'Avaliacao', 'manha', '" + situacao + "', '" + criadoEm + "', '"
						+ criadoEm
						+ "')");
	}

	private void emitirMarcos() {
		ForaDoContexto.chamar(marcos::volta);
	}

	private JsonNode emitido(String tipo) {
		long id = Long.parseLong(campo(2, tipo, "id"));
		return corpo(obterFora("/api/cliente/relatorios/" + id, gestaoB)).get("conteudo");
	}

	@Test
	void car14_com_4_marcados_3_pre_agendados_e_350_reais_o_d20_traz_7_avaliacoes_e_245000_centavos() {
		assertThat(status(pedirFora("PUT", "/api/cliente/relatorios/config", gestaoB, "{\"valor_medio_centavos\":35000}"))).isEqualTo(200);
		emitirMarcos();

		JsonNode conta = emitido("teste_d20").get("conta_em_reais");
		assertThat(conta.get("avaliacoes").asLong()).isEqualTo(7);
		assertThat(conta.get("valor_medio_centavos").asLong()).isEqualTo(35000);
		assertThat(conta.get("total_centavos").asLong()).isEqualTo(245000);
		assertThat(conta.get("fora_do_horario").asLong()).isEqualTo(1);
		assertThat(emitido("teste_d20").has("conta_em_reais_motivo")).isFalse();

		// trocar o valor depois não muda o emitido; a prévia passa a usar o valor novo
		assertThat(status(pedirFora("PUT", "/api/cliente/relatorios/config", gestaoB, "{\"valor_medio_centavos\":50000}"))).isEqualTo(200);
		assertThat(emitido("teste_d20").get("conta_em_reais").get("total_centavos").asLong()).isEqualTo(245000);
		JsonNode previa = corpo(obterFora(PREVIA, gestaoB)).get("conteudo").get("conta_em_reais");
		assertThat(previa.get("total_centavos").asLong()).isEqualTo(350000);
	}

	@Test
	void car14_o_d3_o_d10_e_o_periodo_livre_nunca_trazem_o_bloco() {
		pedirFora("PUT", "/api/cliente/relatorios/config", gestaoB, "{\"valor_medio_centavos\":35000}");
		emitirMarcos();
		for (String tipo : new String[]{"teste_d3", "teste_d10"}) {
			JsonNode conteudo = emitido(tipo);
			assertThat(conteudo.has("conta_em_reais")).as(tipo).isFalse();
			assertThat(conteudo.has("conta_em_reais_motivo")).as(tipo).isFalse();
		}
		JsonNode livre = corpo(pedirFora("POST", "/api/cliente/relatorios", gestaoB, "{\"desde\":\"2026-09-20\",\"ate\":\"2026-10-09\"}")).get("conteudo");
		assertThat(livre.has("conta_em_reais")).isFalse();
		assertThat(livre.has("conta_em_reais_motivo")).isFalse();
	}

	@Test
	void car15_sem_valor_medio_o_bloco_vem_null_com_o_motivo_na_previa_e_no_d20() {
		JsonNode previa = corpo(obterFora(PREVIA, gestaoB)).get("conteudo");
		assertThat(previa.has("conta_em_reais")).isFalse();
		assertThat(previa.get("conta_em_reais_motivo").asString()).isEqualTo("sem_valor_medio");
		emitirMarcos();
		assertThat(emitido("teste_d20").get("conta_em_reais_motivo").asString()).isEqualTo("sem_valor_medio");
		assertThat(emitido("teste_d3").has("conta_em_reais_motivo")).isFalse();
	}

	@Test
	void car15_a_leitura_da_config_sem_valor_devolve_null() {
		var r = obterFora("/api/cliente/relatorios/config", gestaoB);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("valor_medio_centavos").isNull()).isTrue();
		pedirFora("PUT", "/api/cliente/relatorios/config", gestaoB, "{\"valor_medio_centavos\":35000}");
		assertThat(corpo(obterFora("/api/cliente/relatorios/config", gestaoB)).get("valor_medio_centavos").asLong()).isEqualTo(35000);
	}

	@Test
	void o_total_nao_estoura_o_long_nem_a_precisao_do_painel() {
		var conta = CalculoDoRelatorio.conta(new ConteudoDoRelatorio.ProximosPassos(Long.MAX_VALUE / 2, Long.MAX_VALUE / 2), 10_000_000, 0);
		assertThat(conta.totalCentavos()).isEqualTo(CalculoDoRelatorio.TETO_DO_TOTAL_CENTAVOS);
		var normal = CalculoDoRelatorio.conta(new ConteudoDoRelatorio.ProximosPassos(3, 4), 35000, 2);
		assertThat(normal.totalCentavos()).isEqualTo(245000);
	}
}
