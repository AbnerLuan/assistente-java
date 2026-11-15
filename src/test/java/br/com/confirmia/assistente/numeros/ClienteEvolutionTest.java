package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * CA02.12: o cliente da Evolution (evolution_admin.py), exercitado pelas rotas contra a {@link EvolutionFalsa} no
 * loopback: header apikey, timeout de 15 s, LICENSE_REQUIRED antes do status, JSON inválido, status inesperado e
 * nenhuma rota fora do recorte. A conexão recusada está em {@link NumerosSemEvolutionTest}; o webhook de 10 s, em
 * {@link SincronizarWebhookTest}.
 */
class ClienteEvolutionTest extends NumerosComEvolution {

	@Test
	void ca02_12_todo_pedido_leva_a_apikey_e_so_vai_para_as_rotas_do_recorte() {
		long id = semearNumero("b");
		evo.instancia("b", "open", JID_DO_BOT);
		assertThat(status(cadastrar("c", "C"))).isEqualTo(201);
		assertThat(status(sincronizar(id))).isEqualTo(200);
		assertThat(status(consultarStatus(id))).isEqualTo(200);
		assertThat(status(desconectar(id))).isEqualTo(200);
		assertThat(status(delete(id))).isEqualTo(200);
		var pedidos = evo.pedidos();
		assertThat(pedidos).hasSizeGreaterThanOrEqualTo(6);
		assertThat(pedidos).allSatisfy(p -> {
			assertThat(p.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
			assertThat(String.valueOf(p.consulta())).doesNotContain(EvolutionFalsa.CHAVE);
			assertThat(p.caminho()).doesNotContain(EvolutionFalsa.CHAVE);
		});
		var rotas = pedidos.stream().map(p -> EvolutionFalsa.rota(p.metodo(), p.caminho())).collect(java.util.stream.Collectors.toSet());
		assertThat(rotas).isSubsetOf(Set.of("fetch", "state", "logout", "delete", "webhook"));
		assertThat(pedidos).noneMatch(p -> p.caminho().startsWith("/message/") || p.caminho().startsWith("/chat/")
				|| p.caminho().startsWith("/instance/create") || p.caminho().startsWith("/instance/connect/"));
		assertThat(evo.estranhas()).isEmpty();
	}

	@Test
	void ca02_12_cada_chamada_usa_o_metodo_e_o_caminho_da_evolution_2_4() {
		long id = semearNumero("b-1_x");
		evo.instancia("b-1_x", "open", JID_DO_BOT);
		consultarStatus(id);
		desconectar(id);
		var resumo = evo.pedidos().stream().map(p -> p.metodo() + " " + p.caminho()).toList();
		assertThat(resumo).containsExactly("GET /instance/connectionState/b-1_x",
				"GET /instance/fetchInstances", "DELETE /instance/logout/b-1_x");
		assertThat(evo.chamadas("fetch").getFirst().consulta()).isEqualTo("instanceName=b-1_x");
	}

	@ParameterizedTest(name = "estado com {0} => {1}")
	@CsvSource({ "500,evolution_indisponivel", "403,evolution_indisponivel", "nao_json,evolution_indisponivel",
			"vazio,evolution_indisponivel", "inesperado,evolution_indisponivel", "licenca,evolution_licenca",
			"licenca200,evolution_licenca", "licenca500,evolution_licenca", "404,instancia_inexistente_na_evolution" })
	void ca02_12_erros_do_estado_viram_o_codigo_certo_licenca_antes_do_status_e_json_invalido_e_indisponivel(String modo,
			String erro) {
		long id = semearNumero("b", "conectando", "2026-10-12T08:00:00");
		evo.instancia("b", "open", JID_DO_BOT);
		evo.falhar("state", modo);
		var antes = linha(id);
		var r = consultarStatus(id);
		espera502(r, erro);
		assertThat(linha(id)).as("nada é gravado quando a Evolution falha").isEqualTo(antes);
		assertThat(texto(r)).doesNotContain(EvolutionFalsa.HASH).doesNotContain(EvolutionFalsa.qr(999999))
			.doesNotContain(EvolutionFalsa.CHAVE);
		// port: test_ca03_7_rotas_com_evolution_fora_502_nada_gravado, test_ca03_7_instancia_sumiu_...
	}

	@Test
	void ca02_12_resposta_200_com_corpo_vazio_no_estado_e_resposta_invalida_502_indisponivel() {
		long id = semearNumero("b");
		evo.instancia("b", "open", null);
		evo.falhar("state", "vazio");
		espera502(consultarStatus(id), "evolution_indisponivel");
	}

	@Test
	void ca02_12_o_erro_500_com_qr_hash_e_apikey_no_corpo_nao_vaza_na_resposta() {
		long id = semearNumero("b");
		evo.instancia("b", "open", null);
		for (String rota : new String[] { "state", "logout", "delete" }) {
			evo.falhar(rota, "500");
		}
		for (var r : new org.springframework.test.web.servlet.MvcResult[] { consultarStatus(id), desconectar(id),
				delete(id) }) {
			espera502(r, "evolution_indisponivel");
			assertThat(texto(r)).doesNotContain(EvolutionFalsa.HASH).doesNotContain(EvolutionFalsa.qr(999999))
				.doesNotContain(EvolutionFalsa.CHAVE).doesNotContain("interno");
		}
	}

	/** LENTO DE PROPÓSITO: ~15 s. O timeout do cliente da Evolution é de 15 s (evolution_admin.TIMEOUT). */
	@Test
	@Timeout(60)
	void ca02_12_evolution_lenta_estoura_o_timeout_de_15s_da_502_e_nao_retenta() {
		long id = semearNumero("b", "conectando", "2026-10-12T08:00:00");
		evo.instancia("b", "open", null);
		evo.atrasar("state", 18_000);
		var antes = linha(id);
		long inicio = System.nanoTime();
		var r = consultarStatus(id);
		var gasto = Duration.ofNanos(System.nanoTime() - inicio);
		espera502(r, "evolution_indisponivel");
		assertThat(gasto).as("desistiu em ~15 s, não esperou os 18 s da Evolution").isBetween(Duration.ofSeconds(14),
				Duration.ofMillis(17_500));
		assertThat(evo.chamadas("state")).as("sem retentativa").hasSize(1);
		assertThat(linha(id)).isEqualTo(antes);
	}
}
