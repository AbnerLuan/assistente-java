package br.com.confirmia.assistente.atendimento.relatorios;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * CAR.2 e CAR.6 (spec R, R1): a prévia traz os mesmos números de {@code GET /api/atendimento/indicadores} para o mesmo período (o cálculo é o da spec 15), e sem o bloco da
 * "atendimento que vende" as retomadas e os próximos passos vêm {@code null}.
 */
class CalculoDoRelatorioTest extends BaseDosRelatorios {

	private String token;

	@BeforeEach
	void cenario() {
		token = usuarioDoCliente(2, USUARIO_GESTAO_B, "gestao.b", gestao());
		numeroDoCliente(2, 201, "atend-b1");
		// 12/10 segunda 10:00 (dentro do horário), 13/10 terça 20:00 e 14/10 quarta 07:00 (fora do horário)
		conversaComResposta(2, 211, 201, "2026-10-12T10:00:00", 2, "oi");
		conversaComResposta(2, 212, 201, "2026-10-13T20:00:00", 1, "oi");
		conversaComResposta(2, 213, 201, "2026-10-14T07:00:00", 3, "oi");
	}

	@Test
	void car2_a_previa_bate_com_os_indicadores_da_spec_15_no_mesmo_periodo() {
		JsonNode indicadores = corpo(obterFora("/api/atendimento/indicadores?desde=2026-10-12&ate=2026-10-14", token));
		JsonNode numeros = corpo(obterFora("/api/cliente/relatorios/previa?desde=2026-10-12&ate=2026-10-14", token)).get("conteudo").get("numeros");

		assertThat(numeros.get("atendidas").asLong()).isEqualTo(3).isEqualTo(indicadores.get("volume").get("conversas_atendidas").asLong());
		assertThat(numeros.get("fora_do_horario").asLong()).isEqualTo(2).isEqualTo(indicadores.get("fora_do_horario").get("rodadas").asLong());
		assertThat(numeros.get("fora_do_horario_respondidas").asLong()).isEqualTo(indicadores.get("fora_do_horario").get("respondidas").asLong());
		assertThat(numeros.get("primeira_resposta_mediana_s").asDouble())
				.isEqualTo(indicadores.get("tempos").get("primeira_resposta").get("mediana_s").asDouble());
		assertThat(numeros.get("passadas_para_a_equipe").asLong()).isEqualTo(indicadores.get("transferencias").get("total").asLong());
		assertThat(numeros.get("contatos_novos").asLong()).isEqualTo(indicadores.get("volume").get("contatos_novos").asLong());
	}

	@Test
	void car2_a_previa_bate_com_o_inicio_do_painel_no_mesmo_periodo() {
		// O Início conta os últimos 7 dias até hoje (15/10): de 09/10 a 15/10
		JsonNode inicio = corpo(obterFora("/api/cliente/inicio?dias=7", token));
		JsonNode numeros = corpo(obterFora("/api/cliente/relatorios/previa?desde=2026-10-09&ate=2026-10-15", token)).get("conteudo").get("numeros");
		assertThat(numeros.get("atendidas").asLong()).isEqualTo(inicio.get("atendidas").asLong());
		assertThat(numeros.get("fora_do_horario_respondidas").asLong()).isEqualTo(inicio.get("fora_do_horario").asLong());
		assertThat(numeros.get("primeira_resposta_mediana_s").asDouble()).isEqualTo(inicio.get("primeira_resposta_mediana_s").asDouble());
		assertThat(numeros.get("passadas_para_a_equipe").asLong()).isEqualTo(inicio.get("passadas_para_a_equipe").asLong());
	}

	@Test
	void car2_o_mapa_de_hora_e_so_contagem_de_sete_por_vinte_e_quatro() {
		JsonNode mapa = corpo(obterFora("/api/cliente/relatorios/previa?desde=2026-10-12&ate=2026-10-14", token)).get("conteudo").get("mapa_hora");
		assertThat(mapa.size()).isEqualTo(7);
		long total = 0;
		for (JsonNode linha : mapa) {
			assertThat(linha.size()).isEqualTo(24);
			for (JsonNode n : linha) {
				total += n.asLong();
			}
		}
		assertThat(total).isEqualTo(3);
	}

	@Test
	void car6_sem_o_bloco_da_venda_retomadas_e_proximos_passos_vem_null() {
		JsonNode conteudo = corpo(obterFora("/api/cliente/relatorios/previa?desde=2026-10-12&ate=2026-10-14", token)).get("conteudo");
		assertThat(conteudo.has("retomadas")).isTrue();
		assertThat(conteudo.get("retomadas").isNull()).isTrue();
		assertThat(conteudo.get("proximos_passos").isNull()).isTrue();
	}

	@Test
	void sem_as_datas_a_previa_traz_os_sete_dias_que_terminam_ontem() {
		JsonNode conteudo = corpo(obterFora("/api/cliente/relatorios/previa", token)).get("conteudo");
		assertThat(conteudo.get("desde").asString()).isEqualTo("2026-10-08");
		assertThat(conteudo.get("ate").asString()).isEqualTo("2026-10-14");
		assertThat(conteudo.get("dias").asInt()).isEqualTo(7);
	}
}
