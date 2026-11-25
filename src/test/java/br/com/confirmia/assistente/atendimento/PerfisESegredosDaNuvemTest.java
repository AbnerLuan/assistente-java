package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.ia.ClienteAnthropic;
import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/** CA12.39 (garantia 8, lado ATENDIMENTO) e CA12.40 (garantia 5): a sentinela em ATENDIMENTO_LLM_AUTH_VALOR e a chave da Anthropic. */
@TestPropertySource(properties = {"ATENDIMENTO_LLM_AUTH_VALOR=" + BaseDoAtendimento.SEGREDO_SENTINELA, "ATENDIMENTO_LLM_URL=http://127.0.0.1:1"})
@Timeout(240)
class PerfisESegredosDaNuvemTest extends BaseDaNuvem {

	@Autowired
	private ApplicationContext contexto;

	// port: test_spec12_nuvem.py::test_ca12_6_so_decidir_com_tool_choice_forcado (a falsa só vê pedidos do ATENDIMENTO)
	@Test
	void ca12_39_no_atendimento_a_falsa_so_recebe_pedidos_com_a_ferramenta_decidir_e_os_tipos_de_uso_sao_atendimento() {
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("oi").comUso(100, 0, 0, 10));
		ligarSombra();
		cicloCom("um");
		ligar("ia_primeiro");
		cicloCom("dois");
		var ps = PonteDasFalsas.nuvemPedidos();
		assertThat(ps).hasSize(2);
		for (var p : ps) {
			assertThat(p.json().path("tools")).hasSize(1);
			assertThat(p.json().path("tools").get(0).path("name").asString()).isEqualTo("decidir");
			assertThat(p.json().has("system")).isTrue();
		}
		assertThat(usos().stream().map(u -> (String) u.get("tipo")).toList()).containsExactly("atendimento_sombra", "atendimento_resposta");
		assertThat(usos().stream().allMatch(u -> u.get("agente_id") == null)).isTrue();
		assertThat(PonteDasFalsas.nuvemEstranhas()).isEmpty();
		assertThat(PonteDasFalsas.nuvemSemChave()).isEmpty();
	}

	@Test
	void ca12_39_no_atendimento_existem_o_agendador_a_ia_na_nuvem_e_o_cliente_da_nuvem() {
		assertThat(contexto.getBeansOfType(Agendador.class)).hasSize(1);
		assertThat(contexto.getBeansOfType(IaNaNuvem.class)).hasSize(1);
		assertThat(contexto.getBeansOfType(ClienteAnthropic.class)).as("a do PESSOAL e a segunda instância do ATENDIMENTO").isNotEmpty();
	}

	// port: test_spec12_nuvem.py::test_ca12_5_nenhum_segredo_no_prompt_log_ou_resposta
	@Test
	void ca12_40_nenhum_segredo_aparece_em_log_banco_prompt_ou_pedido_e_a_chave_so_no_x_api_key() {
		ligarSombra("ia_instrucoes", "Seja cordial", "ia_base", "Abrimos às 8h");
		PonteDasFalsas.nuvemRoteiro(Nuvem.responder("Olá! CONTEUDO-DA-RESPOSTA"), Nuvem.erroSemRetentativa(401), Nuvem.derrubar(), Nuvem.derrubar(),
				Nuvem.texto("texto"), Nuvem.transferir("m", null));
		for (int i = 0; i < 5; i++) {
			cicloCom("pergunta " + i + " CONTEUDO-DO-CLIENTE-" + i);
		}
		atendente("ok");
		String chave = PonteDasFalsas.anthropicChave();
		var ps = PonteDasFalsas.nuvemPedidos();
		assertThat(ps).isNotEmpty();
		for (var p : ps) {
			assertThat(p.chave()).isEqualTo(chave);
			assertThat(p.texto()).doesNotContain(chave).doesNotContain(SEGREDO_SENTINELA);
		}
		var despejo = new StringBuilder();
		for (String t : jdbc.sql(
				"SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history' AND has_table_privilege(format('%I.%I', schemaname, tablename), 'SELECT') ORDER BY tablename")
				.query(String.class).list()) {
			despejo.append(jdbc.sql("SELECT * FROM \"" + t + "\"").query().listOfRows());
		}
		assertThat(despejo.toString()).doesNotContain(chave).doesNotContain(SEGREDO_SENTINELA);
		assertThat(pedidos().toString()).doesNotContain(chave).doesNotContain(SEGREDO_SENTINELA);
		String tudo = log.tudo();
		assertThat(tudo).doesNotContain(chave).doesNotContain(SEGREDO_SENTINELA);
		// nenhum texto de mensagem, prompt ou corpo de erro da Anthropic no log
		assertThat(tudo).doesNotContain("CONTEUDO-DO-CLIENTE").doesNotContain("CONTEUDO-DA-RESPOSTA").doesNotContain("corpo-de-erro-da-falsa")
				.doesNotContain("Seja cordial").doesNotContain("Abrimos às 8h").doesNotContain("Você é o atendimento automático");
	}

	@Test
	void ca12_40_a_variavel_da_empresa_nao_e_lida_pela_12b_e_a_chave_nunca_vai_a_resposta_do_webhook() {
		var r = postarJson("atend-a", msg(CLI).texto("oi").json());
		assertThat(texto(r)).doesNotContain(PonteDasFalsas.anthropicChave()).doesNotContain(SEGREDO_SENTINELA);
		var achados = new ArrayList<String>();
		for (String nome : contexto.getBeanDefinitionNames()) {
			if (nome.toLowerCase().contains("gateway")) {
				achados.add(nome);
			}
		}
		assertThat(achados).isEmpty();
		assertThat(List.of(contexto.getBean(EmpresaDoAtendimento.class))).hasSize(1);
	}
}
