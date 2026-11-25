package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F2b (CAF2.17, D14): a sincronização da subida e a verificação dos números rodam no cliente da instalação. Um número ativo de B nunca é
 * consultado na Evolution, não tem o webhook sincronizado e não tem o status alterado.
 */
@TestPropertySource(properties = "assistente.numeros.tarefas-de-fundo=true")
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
class TarefasDeFundoEntreClientesQaTest extends BaseDeConexao {

	@Autowired
	private TarefasDeFundo tarefas;

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (701, 'numero-do-cliente-b', 'B', false, true, "
						+ "'desconhecido', now())");
	}

	private String deB(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void caf2_17_qa_a_sincronizacao_da_subida_so_chama_o_webhook_dos_numeros_de_a() throws Exception {
		semearNumero("do-a");
		evo.zerar();
		var antes = deB("SELECT to_jsonb(n)::text FROM numero n WHERE id = 701");
		tarefas.sincronizacaoDaSubida().get(30, TimeUnit.SECONDS);
		var caminhos = evo.chamadas("webhook").stream().map(c -> c.caminho()).toList();
		assertThat(caminhos).contains("/webhook/set/do-a").noneMatch(c -> c.contains("numero-do-cliente-b"));
		assertThat(deB("SELECT to_jsonb(n)::text FROM numero n WHERE id = 701")).isEqualTo(antes);
	}

	@Test
	void caf2_17_qa_a_verificacao_periodica_nao_consulta_nem_altera_o_numero_de_b() {
		semearNumero("do-a-verificado");
		evo.zerar();
		evo.instancia("do-a-verificado", "open", "5500000000001@s.whatsapp.net");
		var antes = deB("SELECT to_jsonb(n)::text FROM numero n WHERE id = 701");
		verificacao.verificarNumeros();
		assertThat(evo.pedidos().stream().map(p -> p.caminho())).noneMatch(c -> c.contains("numero-do-cliente-b"));
		assertThat(deB("SELECT to_jsonb(n)::text FROM numero n WHERE id = 701")).as("o status de B segue como estava").isEqualTo(antes);
	}
}
