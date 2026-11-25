package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** CA02.3 (gancho) e CA02.5 no ATENDIMENTO: só opera instâncias atend-*, e o cadastro cria a config do módulo. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class PerfilDeNumerosAtendimentoTest extends NumerosComEvolution {

	private static final String OUTRO_PERFIL = PerfilDeNumerosPessoalTest.OUTRO_PERFIL;

	@Test
	void ca02_5_cadastrar_sem_atend_no_atendimento_da_422_com_o_texto_do_python() {
		for (String inst : new String[]{"b", "teste", "x-atend-y", "atend"}) {
			var r = cadastrar(inst, "X");
			espera(r, 422, "No atendimento, o identificador da conexão começa por 'atend-'");
		}
		assertThat(contarNumeros()).isEqualTo(1);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_5_cadastrar_atend_no_atendimento_da_201_e_o_webhook_leva_o_token_da_instancia() {
		var r = cadastrar("atend-b", "B");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("webhook_sincronizado").asBoolean()).isTrue();
		assertThat(evo.webhook("atend-b")).isEqualTo(corpoEsperadoDoWebhook("atend-b"));
	}

	@Test
	void ca02_5_operar_numero_sem_prefixo_no_atendimento_da_409_nas_4_rotas_sem_chamar_a_evolution() {
		long id = semearNumero("b");
		evo.instancia("b", "open", JID_DO_BOT);
		var antes = todosOsNumeros();
		espera(sincronizar(id), 409, OUTRO_PERFIL);
		espera(consultarStatus(id), 409, OUTRO_PERFIL);
		espera(desconectar(id), 409, OUTRO_PERFIL);
		espera(delete(id), 409, OUTRO_PERFIL);
		assertThat(todosOsNumeros()).isEqualTo(antes);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_5_o_patch_acha_o_numero_do_outro_perfil_no_atendimento() {
		long id = semearNumero("b");
		var r = patch(id, corpoJson("apelido", "Novo", "ativo", false));
		assertThat(status(r)).isEqualTo(200);
		assertThat(linha(id)).containsEntry("apelido", "Novo").containsEntry("ativo", 0);
	}

	@Test
	void ca02_3_gancho_no_atendimento_cria_a_linha_de_atendimento_config_antes_do_webhook() {
		var visto = new ArrayList<Object>();
		evo.aoReceber("webhook", p -> visto.add(jdbc.sql("SELECT count(*) FROM atendimento_config WHERE numero_id = "
				+ "(SELECT id FROM numero WHERE instancia = 'atend-b')").query(Integer.class).single()));
		var r = cadastrar("atend-b", "B");
		assertThat(status(r)).isEqualTo(201);
		long id = corpo(r).get("id").asLong();
		assertThat(visto).containsExactly(1);
		var config = jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(id).query().singleRow();
		assertThat(config).containsEntry("modo", "desligado").containsEntry("papel", "atendimento");
		assertThat((String) config.get("atualizado_em")).isEqualTo("2026-10-12T10:00:00");
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config WHERE numero_id = ?").param(id)
				.query(Integer.class).single()).isEqualTo(1);
	}

	@Test
	void ca02_3_falha_no_gancho_so_vira_log_a_resposta_continua_201_e_o_webhook_sai() {
		PostgresDeTeste.tirarTabela("atendimento_config");
		var r = cadastrar("atend-b", "B");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("webhook_sincronizado").asBoolean()).isTrue();
		assertThat(linha("atend-b")).isNotNull();
		assertThat(evo.chamadas("webhook")).hasSize(1);
	}

	@Test
	void ca02_3_cadastro_duplicado_no_atendimento_da_409_e_nao_cria_outra_config() {
		assertThat(status(cadastrar("atend-b", "B"))).isEqualTo(201);
		int configs = jdbc.sql("SELECT count(*) FROM atendimento_config").query(Integer.class).single();
		espera(cadastrar("atend-b", "B2"), 409, "Conexão já cadastrada");
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config").query(Integer.class).single()).isEqualTo(configs);
	}

	@Test
	void ca02_5_o_token_do_webhook_do_principal_do_atendimento_bate_com_o_do_python() {
		long id = idDoPrincipal;
		assertThat(status(sincronizar(id))).isEqualTo(200);
		assertThat(evo.webhook("atend-teste")).isEqualTo(corpoEsperadoDoWebhook("atend-teste"));
	}
}
