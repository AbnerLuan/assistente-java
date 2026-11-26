package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.numeros.HealthchecksFalso;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;

/**
 * CAF3.9 e CAF3.13 (spec F3, F3a, D8): a sincronização do webhook da subida e a verificação periódica percorrem os clientes ativos. Com um número ativo
 * em A (cliente da instalação) e outro em B, a volta consulta e atualiza os dois, o healthchecks recebe <b>um</b> ping (sucesso só com todos conectados;
 * {@code /fail} se um número de B está fora há mais de 5 min, com o apelido e sem telefone nem nome de cliente) e a falha de A não impede o B.
 */
@TestPropertySource(properties = "assistente.numeros.tarefas-de-fundo=true")
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class TarefasDeFundoEntreClientesTest extends BaseDeConexao {

	private static final String JID_B = "5500000000077@s.whatsapp.net";
	private static final String OK = "/" + HealthchecksFalso.SEGREDO;
	private static final String FAIL = "/" + HealthchecksFalso.SEGREDO + "/fail";

	@Autowired
	private TarefasDeFundo tarefas;
	@MockitoSpyBean
	private RepositorioDeNumeros numeros;

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente Secreto B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, telefone, principal, ativo, status, criado_em) VALUES (701, 'numero-do-cliente-b', 'Apelido B', "
						+ "'5511900000077', false, true, 'desconhecido', now())");
		evo.instancia("numero-do-cliente-b", "open", JID_B);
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

	private void falharNoClienteA() {
		org.mockito.Mockito.doAnswer(chamada -> {
			if (ContextoDoCliente.exigir().valor() == 1) {
				throw new IllegalStateException("falha forçada no cliente A");
			}
			return chamada.callRealMethod();
		}).when(numeros).listar();
	}

	@Test
	void caf3_9_a_sincronizacao_da_subida_sincroniza_os_numeros_dos_dois_clientes() throws Exception {
		semearNumero("do-a");
		evo.zerar();
		evo.instancia("do-a", "open", null);
		tarefas.sincronizacaoDaSubida().get(30, TimeUnit.SECONDS);
		var caminhos = evo.chamadas("webhook").stream().map(c -> c.caminho()).toList();
		assertThat(caminhos).contains("/webhook/set/do-a", "/webhook/set/numero-do-cliente-b");
	}

	@Test
	void caf3_9_a_verificacao_atualiza_o_status_dos_dois_clientes_e_pinga_uma_vez_so() {
		semearNumero("do-a-verificado");
		evo.instancia("do-a-verificado", "open", "5500000000078@s.whatsapp.net");
		ForaDoContexto.executar(() -> assertThat(verificacao.verificarNumeros()).isEmpty());
		assertThat(statusDe(idDoPrincipal)).isEqualTo("conectado");
		assertThat(deB("SELECT status FROM numero WHERE id = 701")).as("o número de B foi consultado e atualizado").isEqualTo("conectado");
		assertThat(hc.pings().stream().map(p -> p.metodo() + " " + p.caminho()).toList()).as("um ping só, de todos os clientes").containsExactly("GET " + OK);
	}

	@Test
	void caf3_9_numero_de_b_fora_ha_mais_de_5_min_da_fail_com_o_apelido_e_sem_telefone_nem_nome_de_cliente() {
		evo.instancia("numero-do-cliente-b", "close", JID_B);
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE numero SET status = 'desconectado', status_em = '" + ha(10) + "' WHERE id = 701");
		var problemas = ForaDoContexto.chamar(verificacao::verificarNumeros);
		assertThat(problemas).hasSize(1);
		assertThat(problemas.getFirst()).startsWith("Apelido B (desde ");
		assertThat(hc.pings()).hasSize(1);
		assertThat(hc.pings().getFirst().metodo() + " " + hc.pings().getFirst().caminho()).isEqualTo("POST " + FAIL);
		assertThat(hc.pings().getFirst().corpo()).startsWith("Desconectados: Apelido B (desde ").doesNotContain("5511900000077").doesNotContain("Secreto");
		assertThat(statusDe(idDoPrincipal)).as("o de A, conectado, segue certo").isEqualTo("conectado");
	}

	@Test
	void caf3_9_o_ciclo_sem_resposta_de_a_nao_e_zerado_pela_volta_de_b() {
		evo.zerar(); // o principal de A sumiu da Evolution: 404 em connectionState; o número de B responde
		evo.instancia("numero-do-cliente-b", "open", JID_B);
		assertThat(ForaDoContexto.chamar(verificacao::verificarNumeros)).isEmpty();
		assertThat(ForaDoContexto.chamar(verificacao::verificarNumeros)).isEmpty();
		assertThat(ForaDoContexto.chamar(verificacao::verificarNumeros)).as("o terceiro ciclo seguido de A entra no alerta, com B no meio de cada volta")
				.containsExactly("Principal (Evolution sem resposta)");
	}

	@Test
	void caf3_9_o_aviso_de_pareamento_duplicado_e_um_por_volta_e_nao_reaparece_a_cada_cliente(CapturedOutput saida) {
		String dono = "5500000000088@s.whatsapp.net";
		semearNumero("dup-a1");
		semearNumero("dup-a2");
		evo.instancia("dup-a1", "open", dono);
		evo.instancia("dup-a2", "open", dono);
		ForaDoContexto.executar(verificacao::verificarNumeros);
		ForaDoContexto.executar(verificacao::verificarNumeros);
		assertThat(saida.getAll().split("Este celular também está conectado na instância", -1).length - 1)
				.as("os dois avisos saem na primeira volta e não se repetem na segunda (B não apaga os de A)").isEqualTo(2);
	}

	@Test
	void caf3_13_a_falha_do_cliente_a_na_verificacao_nao_impede_o_b_o_laco_segue_e_o_ping_e_de_falha(CapturedOutput saida) {
		falharNoClienteA();
		var problemas = ForaDoContexto.chamar(verificacao::verificarNumeros);
		assertThat(deB("SELECT status FROM numero WHERE id = 701")).as("B tratado na mesma volta").isEqualTo("conectado");
		assertThat(saida.getAll()).contains("Tarefa verificação dos números: falha no cliente 1").doesNotContain("falha forçada no cliente");
		assertThat(problemas).as("o cliente que falhou conta como falha").hasSize(1);
		assertThat(hc.pings()).hasSize(1);
		assertThat(hc.pings().getFirst().caminho()).isEqualTo(FAIL);
		// sem a falha, A é tratado na volta seguinte
		org.mockito.Mockito.reset(numeros);
		hc.zerar();
		assertThat(ForaDoContexto.chamar(verificacao::verificarNumeros)).isEmpty();
		assertThat(statusDe(idDoPrincipal)).isEqualTo("conectado");
		assertThat(hc.pings().stream().map(p -> p.metodo() + " " + p.caminho()).toList()).containsExactly("GET " + OK);
	}

	@Test
	void caf3_13_a_falha_do_cliente_a_na_sincronizacao_da_subida_nao_impede_o_b(CapturedOutput saida) throws Exception {
		// o percurso limita o log de uma falha que se repete (10 min por tarefa e cliente): o relógio de teste anda para esta falha não ser a repetição de uma anterior
		relogio.avancar(java.time.Duration.ofMinutes(11));
		// A sincronização do boot (tarefas-de-fundo=true) corre junto com o TRUNCATE do limpar() do primeiro teste e pode ter falhado nesse instante; o percurso só
		// loga a 1ª falha de cada (tarefa, cliente) por 10 min. Uma volta saudável agora o tira de "falhando" (e prova que o estado é limpo) antes de forçar a falha.
		tarefas.sincronizacaoDaSubida().get(30, TimeUnit.SECONDS);
		falharNoClienteA();
		evo.zerar();
		evo.instancia("numero-do-cliente-b", "open", JID_B);
		tarefas.sincronizacaoDaSubida().get(30, TimeUnit.SECONDS);
		var caminhos = evo.chamadas("webhook").stream().map(c -> c.caminho()).toList();
		assertThat(caminhos).contains("/webhook/set/numero-do-cliente-b");
		assertThat(saida.getAll()).contains("Tarefa sincronização do webhook na subida: falha no cliente 1").doesNotContain("falha forçada no cliente");
	}
}
