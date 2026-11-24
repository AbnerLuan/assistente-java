package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CA07.1 e CA07.4 no ATENDIMENTO: so atend-*, e o gancho numero_criado cria a linha de atendimento_config. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class ConectarNovoAtendimentoTest extends BaseDeConexao {

	@Test
	void ca07_1_atend_joao_da_201_e_cria_a_linha_de_atendimento_config() {
		var r = conectarNovo("atend-joao", "João");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		long id = corpo(r).get("numero").get("id").asLong();
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config WHERE numero_id = ?").param(id)
				.query(Integer.class).single()).isEqualTo(1);
		assertThat(ordem()).containsExactly("fetch", "create", "webhook", "state");
		assertThat(evo.webhook("atend-joao").get("webhook").get("url").asString())
				.endsWith("/webhook/evolution/atend-joao/" + tokenDoWebhook("atend-joao"));
		assertThat(evo.chamadas("create").getFirst().json().get("instanceName").asString()).isEqualTo("atend-joao");
	}

	@Test
	void ca07_1_o_gancho_so_roda_depois_do_sucesso_nada_de_config_quando_a_criacao_falha() {
		evo.falhar("webhook", "500");
		espera502(conectarNovo("atend-joao", "João"), "evolution_indisponivel");
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config WHERE numero_id NOT IN (SELECT id FROM numero)")
				.query(Integer.class).single()).isZero();
		assertThat(linha("atend-joao")).isNull();
	}

	@Test
	void ca07_4_sem_atend_no_atendimento_da_422_com_o_texto_do_python_sem_evolution() {
		espera(post("/api/numeros/conectar-novo", corpoJson("instancia", "joao-vendas", "apelido", "J")), 422,
				"No atendimento, o identificador da conexão começa por 'atend-'");
		assertThat(evo.pedidos()).isEmpty();
		assertThat(contarNumeros()).isEqualTo(1);
	}

	@Test
	void ca07_20_o_atendimento_nao_cria_instancia_do_pessoal_mesmo_ja_existindo_no_bot() {
		semearNumero("joao-vendas");
		espera(post("/api/numeros/conectar-novo", corpoJson("instancia", "joao-vendas", "apelido", "J")), 422,
				"No atendimento, o identificador da conexão começa por 'atend-'");
		assertThat(evo.pedidos()).isEmpty();
	}
}
