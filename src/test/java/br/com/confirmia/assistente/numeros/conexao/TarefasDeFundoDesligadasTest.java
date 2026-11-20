package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** CA07.19 com a chave desligada (a dos testes, application.properties): nenhuma tarefa roda e nenhum pedido sai na subida. */
class TarefasDeFundoDesligadasTest extends BaseDeConexao {

	@Autowired
	private TarefasDeFundo tarefas;

	@Test
	void ca07_19_chave_desligada_nenhuma_das_duas_tarefas_roda() {
		assertThat(env.getProperty("assistente.numeros.tarefas-de-fundo")).isEqualTo("false");
		assertThat(tarefas.ativas()).isFalse();
		assertThat(tarefas.verificacaoAgendada()).isFalse();
	}

	@Test
	void ca07_19_chave_desligada_a_sincronizacao_da_subida_nao_faz_pedido_nenhum() throws Exception {
		semearNumero("b");
		tarefas.sincronizacaoDaSubida().get(10, TimeUnit.SECONDS);
		assertThat(evo.pedidos()).isEmpty();
	}
}
