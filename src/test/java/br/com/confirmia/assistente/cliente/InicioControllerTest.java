package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CAP.4 (spec P, D7): o Início do cliente B tem os mesmos números da {@code GET /api/atendimento/indicadores} do mesmo período (a mesma fonte), {@code retomadas} e
 * {@code proximos_passos} são {@code null}, o corpo não tem telefone, nome de contato nem {@code jid}, e nada de A entra. Hoje é quinta 15/10/2026 (horário comercial das 8 às 12).
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class InicioControllerTest extends BaseDoPainelDoCliente {

	private String tokenDeB;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente());
		// B: duas conversas atendidas pela IA (uma às 20h, fora do horário; outra às 9h, dentro), uma que a IA passou para a equipe e ninguém respondeu
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		conversaComResposta(2, 211, 201, "5542999990011@s.whatsapp.net", "2026-10-14T20:00:00", 1);
		conversaComResposta(2, 212, 201, "5542999990012@s.whatsapp.net", "2026-10-14T09:00:00", 5);
		conversaComResposta(2, 213, 201, "5542999990013@s.whatsapp.net", "2026-10-15T13:00:00", 2);
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES (213, 'estado_alterado', 'ia', 'humano', 'ia', '{}', '2026-10-15T13:02:00')",
				"UPDATE atendimento_conversa SET estado = 'humano', aguardando_humano_desde = '2026-10-15T13:02:00' WHERE conversa_id = 213");
		// A: muito mais movimento, para o número de A aparecer se vazasse
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		for (int i = 0; i < 6; i++) {
			conversaComResposta(1, 111 + i, 101, "554299999002" + i + "@s.whatsapp.net", "2026-10-14T20:3" + i + ":00", 1);
		}
	}

	private JsonNode inicio(String dias) {
		var r = dias == null ? obterFora("/api/cliente/inicio", tokenDeB) : obterFora("/api/cliente/inicio?dias=" + dias, tokenDeB);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void cap4_os_numeros_batem_com_os_indicadores_do_mesmo_periodo() {
		var inicio = inicio("7");
		var indicadores = corpo(obterFora("/api/atendimento/indicadores?desde=2026-10-09&ate=2026-10-15", tokenDeB));
		assertThat(inicio.get("periodo").get("desde").asString()).isEqualTo("2026-10-09");
		assertThat(inicio.get("periodo").get("ate").asString()).isEqualTo("2026-10-15");
		assertThat(inicio.get("atendidas").asLong()).isEqualTo(indicadores.get("volume").get("conversas_atendidas").asLong()).isEqualTo(3);
		assertThat(inicio.get("fora_do_horario").asLong()).isEqualTo(indicadores.get("fora_do_horario").get("respondidas").asLong()).isPositive();
		assertThat(inicio.get("primeira_resposta_mediana_s").asDouble())
				.isEqualTo(indicadores.get("tempos").get("primeira_resposta").get("mediana_s").asDouble());
		assertThat(inicio.get("passadas_para_a_equipe").asLong()).isEqualTo(indicadores.get("transferencias").get("total").asLong()).isEqualTo(1);
		var antes = indicadores.get("anterior");
		assertThat(inicio.get("anterior").get("atendidas").asLong()).isEqualTo(antes.get("volume").get("conversas_atendidas").asLong());
		assertThat(inicio.get("anterior").get("fora_do_horario").asLong()).isEqualTo(antes.get("fora_do_horario").get("respondidas").asLong());
		assertThat(inicio.get("esperando_agora").asLong()).isEqualTo(1);
		assertThat(inicio.get("sem_resposta_agora").asLong())
				.isEqualTo(corpo(obterFora("/api/atendimento/indicadores/sem-resposta", tokenDeB)).get("total").asLong());
	}

	@Test
	void cap4_retomadas_e_proximos_passos_sao_nulos_e_o_periodo_padrao_e_de_7_dias() {
		var inicio = inicio(null);
		assertThat(inicio.has("retomadas")).isTrue();
		assertThat(inicio.get("retomadas").isNull()).isTrue();
		assertThat(inicio.get("proximos_passos").isNull()).isTrue();
		assertThat(inicio.get("periodo").get("desde").asString()).isEqualTo("2026-10-09");
	}

	@Test
	void cap4_trinta_dias_vai_ate_o_dia_16_de_setembro() {
		assertThat(inicio("30").get("periodo").get("desde").asString()).isEqualTo("2026-09-16");
	}

	@Test
	void cap4_o_corpo_nao_tem_telefone_nome_nem_jid_e_nada_de_a() {
		for (String dias : new String[]{"7", "30"}) {
			String corpo = inicio(dias).toString();
			assertThat(corpo).doesNotContain("jid").doesNotContain("whatsapp.net").doesNotContain("telefone").doesNotContain("Contato")
					.doesNotContain("55429999").doesNotContain("Recepcao");
		}
		// os 6 de A (20:30 em diante) nunca entram: B tem 3 conversas
		assertThat(inicio("7").get("atendidas").asLong()).isEqualTo(3);
	}

	@Test
	void cap4_dias_fora_da_lista_da_422() {
		for (String dias : new String[]{"0", "1", "8", "31", "abc", "-7"}) {
			assertThat(status(obterFora("/api/cliente/inicio?dias=" + dias, tokenDeB))).as(dias).isEqualTo(422);
		}
	}

	@Test
	void cap4_sem_a_funcao_dos_indicadores_o_inicio_da_403() {
		String semFuncao = usuarioDoCliente(2, 291, "sem.indicadores", java.util.Map.of("atendimento_conversas", "ver"));
		var r = obterFora("/api/cliente/inicio", semFuncao);
		assertThat(status(r)).isEqualTo(403);
		assertThat(texto(r)).isEqualTo("{\"detail\":\"atendimento_indicadores\"}");
	}
}
