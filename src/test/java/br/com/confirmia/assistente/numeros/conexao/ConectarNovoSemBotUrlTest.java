package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CA07.5 com BOT_URL_INTERNA vazio: o webhook nem e tentado, o numero e apagado e a criacao desfeita. */
@TestPropertySource(properties = "assistente.bot-url-interna-url=")
class ConectarNovoSemBotUrlTest extends BaseDeConexao {

	// port: test_ca03_2_sem_bot_url_interna_exclui_instancia
	@Test
	void ca07_5_sem_bot_url_interna_da_502_apaga_o_numero_e_exclui_a_instancia_criada() {
		espera502(conectarNovo("joao-vendas", "J"), "evolution_indisponivel");
		assertThat(linha("joao-vendas")).isNull();
		assertThat(evo.chamadas("webhook")).isEmpty();
		assertThat(evo.chamadas("delete")).hasSize(1);
		assertThat(evo.instancias()).doesNotContainKey("joao-vendas");
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
	}
}
