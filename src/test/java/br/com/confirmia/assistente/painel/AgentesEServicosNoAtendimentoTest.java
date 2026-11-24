package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.servicos.ServicoFalso;

/**
 * CA05.5, CA05.9, CA05.12 e CA05.13 no perfil ATENDIMENTO: o dono usa agentes e serviços como no PESSOAL, com a lista de
 * ferramentas do perfil ({@code web_search}, {@code historico}); o usuário nunca (403, ver
 * {@code PermissoesDoPainelAtendimentoTest}). A conversa de destino MODULO não conta como uso de agente.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class AgentesEServicosNoAtendimentoTest extends BaseDePainel {

	private static final String EXISTEM = "Existem: ['web_search', 'historico']";

	@Test
	void ca05_5_o_dono_cria_edita_duplica_e_exclui_agente_no_atendimento() {
		String dono = tokenDoDono();
		var r = post("/api/agentes", dono, mapa("nome", "Agente Teste", "system_prompt", "p", "ferramentas",
				List.of("web_search", "historico")));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		long id = inteiro(r, "id");
		assertThat(status(put("/api/agentes/" + id, dono, corpoDoAgente("Agente Teste 2", "q")))).isEqualTo(200);
		var copia = semCorpo("POST", "/api/agentes/" + id + "/duplicar", dono);
		assertThat(status(copia)).isEqualTo(201);
		assertThat(corpo(copia).get("nome").asString()).isEqualTo("Agente Teste 2 (cópia)");
		assertThat(status(apagar("/api/agentes/" + id, dono))).isEqualTo(204);
		assertThat(status(obter("/api/agentes/" + id + "/conversas", dono))).isEqualTo(404);
	}

	@Test
	void ca05_5_lembretes_e_central_nao_existem_no_atendimento_422_com_a_lista_do_perfil() {
		for (String ferramenta : List.of("lembretes", "central")) {
			var r = post("/api/agentes", tokenDoDono(),
					mapa("nome", "x", "system_prompt", "p", "ferramentas", List.of(ferramenta)));
			espera(r, 422, "Ferramentas desconhecidas: ['" + ferramenta + "']. " + EXISTEM);
		}
		assertThat(contarAgentes()).isZero();
	}

	@Test
	void ca05_5_ferramenta_do_outro_perfil_no_banco_sai_filtrada() {
		long id = agente("Herdado", "p", "m", "[\"lembretes\", \"historico\", \"central\", \"web_search\"]", 1);
		var a = corpo(obter("/api/agentes/" + id, tokenDoDono()));
		assertThat(textos(a.get("ferramentas"))).containsExactly("historico", "web_search");
	}

	@Test
	void ca05_6_conversa_de_modulo_nao_e_uso_de_agente_e_conversa_de_agente_herdada_ainda_barra() {
		long n = principal("atend-teste");
		long a = agente("A");
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) "
				+ "VALUES (?, '5500000000001@s.whatsapp.net', 'individual', 'MODULO', 'atendimento', 1, '2026-10-01T00:00:00')")
				.param(n).update();
		assertThat(status(put("/api/agentes/" + a, tokenDoDono(), mapa("nome", "A", "system_prompt", "p", "ativo", false))))
				.isEqualTo(200);
		long b = agente("B");
		conversa(n, "5500000000002@s.whatsapp.net", "AGENTE", b, 1, null);
		espera(apagar("/api/agentes/" + b, tokenDoDono()), 409,
				"Ainda é destino de: ['5500000000002@s.whatsapp.net']. Mude o destino delas antes.");
	}

	@Test
	void ca05_8_as_conversas_do_agente_no_atendimento_devolvem_a_lista_sem_destino_nome() {
		// No ATENDIMENTO os destinos são só MODULO (roteamento.py:241-252): select_conversa não junta com agente,
		// então destino_nome vem null mesmo com destino AGENTE (rotas.py:1370-1385).
		long n = principal("atend-teste");
		long a = agente("A");
		conversa(n, "5500000000001@s.whatsapp.net", "AGENTE", a, 1, "2026-10-12T09:00:00");
		var lista = corpo(obter("/api/agentes/" + a + "/conversas", tokenDoDono()));
		assertThat(lista.size()).isEqualTo(1);
		assertThat(lista.get(0).get("destino_nome").isNull()).as(lista.toString()).isTrue();
	}

	@Test
	void ca05_9_o_dono_gerencia_servicos_e_a_mascara_nao_se_aplica_a_ele() {
		String dono = tokenDoDono();
		var r = post("/api/servicos", dono, mapa("nome", "Servico Teste", "webhook_url", "http://10.0.0.5/x", "headers",
				Map.of("Authorization", "Bearer abc")));
		assertThat(status(r)).isEqualTo(201);
		long id = inteiro(r, "id");
		assertThat(corpo(obter("/api/servicos/" + id, dono)).get("headers").get("Authorization").asString()).isEqualTo("Bearer abc");
		assertThat(status(put("/api/servicos/" + id, dono, corpoDoServico("Servico Teste", "http://10.0.0.6/x")))).isEqualTo(200);
		assertThat(status(apagar("/api/servicos/" + id, dono))).isEqualTo(204);
	}

	@Test
	void ca05_12_o_dono_testa_servico_no_atendimento_com_a_liberacao_e_o_ping_chega_ao_falso() {
		var falso = ServicoFalso.compartilhado();
		falso.zerar();
		var r = post("/api/servicos/testar", tokenDoDono(),
				mapa("nome", "T", "webhook_url", falso.url("/ok"), "permite_rede_interna", true));
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();
		assertThat(falso.pedidos()).hasSize(1);
		assertThat(falso.pedidos().getFirst().json().get("tipo").asString()).isEqualTo("ping");
		assertThat(evo.pedidos()).isEmpty();
	}
}
