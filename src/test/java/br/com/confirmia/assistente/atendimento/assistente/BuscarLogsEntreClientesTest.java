package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * CAF2.20 (spec F2, F2b, D11), a assistente técnica: a ferramenta {@code buscar_logs} lê o log do servidor, que mistura clientes; só quem pergunta
 * no cliente da instalação a tem. Para o cliente B, mesmo com a função dos logs, ela some das definições e a execução devolve o aviso de "sem
 * permissão" de hoje; no cliente da instalação continua funcionando.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class BuscarLogsEntreClientesTest extends TesteBase {

	private static final Map<String, String> COM_LOGS = Map.of("logs", "ver");
	private static final Map<String, String> SEM_LOGS = Map.of("agentes", "ver");

	@Autowired
	private FerramentasDaAssistente ferramentas;

	private boolean temBuscarLogs(java.util.List<Map<String, Object>> definicoes) {
		return definicoes.stream().anyMatch(d -> "buscar_logs".equals(d.get("name")));
	}

	@Test
	void caf2_20_no_cliente_da_instalacao_a_ferramenta_dos_logs_continua_disponivel() {
		semear(momento(0), "ERROR", "assistente", "registro de teste do cliente da instalacao", null);
		assertThat(ferramentas.ferramentaPermitida("buscar_logs", COM_LOGS)).isTrue();
		assertThat(temBuscarLogs(ferramentas.definicoes(COM_LOGS))).isTrue();
		var r = ferramentas.executar("buscar_logs", Map.of(), COM_LOGS);
		assertThat(r.erro()).isFalse();
		assertThat(r.texto()).contains("registro de teste do cliente da instalacao");
		// sem a função, o aviso é o de sempre
		assertThat(ferramentas.executar("buscar_logs", Map.of(), SEM_LOGS).erro()).isTrue();
	}

	@Test
	void caf2_20_para_o_cliente_b_a_ferramenta_some_e_a_execucao_devolve_o_aviso_de_sem_permissao() {
		semear(momento(0), "ERROR", "assistente", "registro de teste que b nao pode ler", null);
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		String semFuncao = ferramentas.executar("buscar_logs", Map.of(), SEM_LOGS).texto();
		ForaDoContexto.executar(() -> ContextoDoCliente.executar(new IdDoCliente(2), () -> {
			assertThat(ferramentas.ferramentaPermitida("buscar_logs", COM_LOGS)).isFalse();
			assertThat(temBuscarLogs(ferramentas.definicoes(COM_LOGS))).isFalse();
			var r = ferramentas.executar("buscar_logs", Map.of(), COM_LOGS);
			assertThat(r.erro()).isTrue();
			assertThat(r.texto()).doesNotContain("registro de teste").isEqualTo(semFuncao);
			// a chamada interna (sem pessoa por trás) também não atravessa
			var interna = ferramentas.executar("buscar_logs", Map.of());
			assertThat(interna.erro()).isTrue();
			assertThat(interna.texto()).doesNotContain("registro de teste");
			// as outras ferramentas seguem como sempre
			assertThat(ferramentas.ferramentaPermitida("estado_numeros", Map.of())).isTrue();
		}));
	}
}
