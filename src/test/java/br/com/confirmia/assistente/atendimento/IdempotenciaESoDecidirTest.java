package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/** CA12.37 (idempotência, garantia 7) e CA12.38 (só decidir, garantia 6), na nuvem. */
@Timeout(240)
class IdempotenciaESoDecidirTest extends BaseDaNuvem {

	private static final Pattern UUID_V4 = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");

	private Map<String, String> fotoDasTabelas() {
		var foto = new TreeMap<String, String>();
		var tabelas = jdbc.sql(
				"SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history' AND has_table_privilege(format('%I.%I', schemaname, tablename), 'SELECT') ORDER BY tablename")
				.query(String.class).list();
		for (String t : tabelas) {
			if (List.of("atendimento_pedido", "uso", "atendimento_conversa").contains(t)) {
				continue;
			}
			foto.put(t, jdbc.sql("SELECT * FROM \"" + t + "\" ORDER BY ctid").query().listOfRows().toString());
		}
		return foto;
	}

	// port: test_spec12_nuvem.py::test_mensagens_simultaneas_do_mesmo_cliente_um_pedido
	@Test
	void ca12_37_o_mesmo_key_id_entregue_5_vezes_da_um_pedido_e_um_envio() {
		ligar("ia_primeiro");
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("Olá!"));
		for (int i = 0; i < 5; i++) {
			postar("atend-a", msg(CLI, "ID-REPETIDO-1").texto("oi"));
		}
		esperarMensagens(numA, CLI, 1);
		aquietarAtendimento();
		assertThat(mensagensDaConversa()).hasSize(1);
		vencer();
		rodarAgendador();
		rodarAgendador();
		assertThat(pedidos()).hasSize(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_16_reinicio_depois_do_envio_nao_duplica
	@Test
	void ca12_37_o_pedido_nunca_e_enviado_duas_vezes_nem_com_dois_ciclos_e_a_recuperacao_juntos() {
		ligar("ia_primeiro");
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("Olá!"));
		cliente("oi");
		vencer();
		var tarefas = new ArrayList<Callable<Object>>();
		tarefas.add(() -> agendador.ciclo());
		tarefas.add(() -> agendador.ciclo());
		var r = emParalelo(tarefas);
		for (Object o : r) {
			if (o instanceof List<?> l) {
				esperar(l.stream().map(x -> (Thread) x).toList());
			}
		}
		// A subida vem depois (no Python, _reiniciar() == 0, com batimento recente: um deploy) e o ciclo seguinte nada reenvia. A subida
		// concorrente com ciclos vivos não existe (corre antes do primeiro ciclo) e interromperia um pedido em curso por construção.
		agendador.bater(agora());
		assertThat(agendador.recuperarInterrompidos()).isZero();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(pedidos()).hasSize(1);
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_3_request_segue_o_contrato (Idempotency-Key = pedido_id)
	@Test
	void ca12_37_cada_pedido_tem_um_uuid_proprio_gravado_antes_da_chamada_e_entregue_ao_provedor() {
		ligarSombra();
		cliente("oi");
		vencer();
		PonteDasFalsas.nuvemPadrao(Nuvem.naoResponder("x"));
		PonteDasFalsas.nuvemSegurar();
		var t = agendador.ciclo();
		assertThat(PonteDasFalsas.nuvemAguardar(1)).isTrue();
		var p = pedidoUnico();
		assertThat((String) p.get("pedido_id")).matches(UUID_V4);
		assertThat(p.get("concluido_em")).as("gravado antes da chamada, ainda em aberto").isNull();
		PonteDasFalsas.nuvemLiberar();
		esperar(t);
		cliente("outra");
		vencer();
		rodarAgendador();
		var ps = pedidos();
		assertThat(ps).hasSize(2);
		assertThat(ps.get(0).get("pedido_id")).isNotEqualTo(ps.get(1).get("pedido_id"));
	}

	// ---------------- CA12.38 ----------------

	// port: test_spec12_nuvem.py::test_ca12_3_fora_do_contrato_ponta_a_ponta_grava_erro_e_custo / test_ca12_6_so_decidir_com_tool_choice_forcado
	@ParameterizedTest
	@ValueSource(strings = {"web_search", "central_lancar", "central_resumo", "executar_sql", "Decidir"})
	void ca12_38_tool_use_de_outro_nome_fica_fora_do_contrato_e_nenhuma_tabela_alem_de_pedido_e_uso_muda(String nome) {
		ligarSombra();
		cliente("oi");
		vencer();
		var antes = fotoDasTabelas();
		PonteDasFalsas.nuvemRoteiro(Nuvem.ferramenta(nome, Map.of("query", "x", "acao", "responder", "mensagens", List.of("oi"))));
		rodarAgendador();
		var p = pedidoUnico();
		assertThat(p.get("erro")).isEqualTo("fora_do_contrato");
		assertThat(fotoDasTabelas()).isEqualTo(antes);
		assertThat(usos()).hasSize(1);
		assertThat(envios()).isEmpty();
		var enviado = PonteDasFalsas.nuvemPedidos().getFirst().json();
		assertThat(enviado.path("tools")).hasSize(1);
		assertThat(enviado.path("tools").get(0).path("name").asString()).isEqualTo("decidir");
		assertThat(enviado.path("tool_choice").path("name").asString()).isEqualTo("decidir");
		assertThat(enviado.path("tool_choice").path("disable_parallel_tool_use").asBoolean()).isTrue();
		assertThat(enviado.path("thinking").path("type").asString()).isEqualTo("disabled");
		assertThat(enviado.toString()).doesNotContain("web_search");
	}
}
