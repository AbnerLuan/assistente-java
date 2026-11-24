package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * D3 da spec 07: {@code reiniciar} e {@code esquecer} limpam exatamente o que reiniciar_estado e _esquecer do Python
 * limpam (numeros.py:289-303), inclusive o que NAO limpam (pareamentos, criando e ciclos sem resposta).
 */
class EstadoDasConexoesTest extends BaseDeConexao {

	/** Enche todos os dicionarios que o reiniciar_estado limpa, para o numero (instancia "b", id devolvido). */
	private long encher() {
		long id = numero("b", "close");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(1)); // QR + ultimoAtivo (com pareamento: nao e sessao perdida)
		conexao(id, "close", 408); // motivo da queda
		for (int i = 0; i < 10; i++) {
			conexao(id, "close", 440); // conflito
		}
		avancar(31); // fora da janela de 30 s da atividade
		maquina.iniciarConexao(num(id), "manual", "close", null); // um connect: ultimoConnect e origem "painel"
		return id;
	}

	@Test
	void ca07_3_reiniciar_limpa_exatamente_o_que_o_python_limpa() {
		long id = encher();
		assertThat(estado.ultimoAtivo("b")).isPresent();
		assertThat(estado.qrAtual("b")).isPresent();
		assertThat(estado.motivoDaQueda("b")).isEqualTo("440");
		assertThat(estado.conflitoAtivo("b")).isTrue();
		assertThat(estado.origemDoConnect("b")).hasValue("painel");
		assertThat(estado.ultimoConnect("b")).isPresent();
		estado.reiniciar();
		assertThat(estado.ultimoAtivo("b")).isEmpty();
		assertThat(estado.ultimoConnect("b")).isEmpty();
		assertThat(estado.qrAtual("b")).isEmpty();
		assertThat(estado.motivoDaQueda("b")).isNull();
		assertThat(estado.conflitoAtivo("b")).isFalse();
		assertThat(estado.origemDoConnect("b")).isEmpty();
		assertThat(estado.aviso("b")).isEmpty();
		assertThat(estado.sessaoPerdidaLogada("b")).isFalse();
		assertThat(id).isPositive();
	}

	@Test
	void ca07_3_reiniciar_nao_zera_pareamentos_criando_nem_ciclos_sem_resposta() {
		long id = numero("b", "close");
		estado.marcarPareamento(id);
		estado.marcarCriando("joao-vendas");
		evo.falhar("state", "500");
		verificacao.verificarNumeros(); // um ciclo sem resposta para o "b"
		assertThat(estado.ciclosSemResposta(id)).isEqualTo(1);
		estado.reiniciar();
		assertThat(estado.pareamentoDe(id)).isPresent();
		assertThat(estado.emCriacao("joao-vendas")).isTrue();
		assertThat(estado.ciclosSemResposta(id)).isEqualTo(1);
		// o apoio de teste zera tudo
		estado.reiniciarTudo();
		assertThat(estado.pareamentoDe(id)).isEmpty();
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
		assertThat(estado.ciclosSemResposta(id)).isZero();
	}

	@Test
	void ca07_3_esquecer_limpa_a_instancia_e_a_reconexao_do_numero_mas_nao_o_pareamento() {
		long id = encher();
		estado.marcarPareamento(id);
		estado.esquecer(num(id));
		assertThat(estado.ultimoAtivo("b")).isEmpty();
		assertThat(estado.ultimoConnect("b")).isEmpty();
		assertThat(estado.qrAtual("b")).isEmpty();
		assertThat(estado.motivoDaQueda("b")).isNull();
		assertThat(estado.conflitoAtivo("b")).isFalse();
		assertThat(estado.origemDoConnect("b")).isEmpty();
		assertThat(estado.sessaoPerdidaLogada("b")).isFalse();
		// _esquecer nao tira _pareamentos: quem tira e o excluir
		assertThat(estado.pareamentoDe(id)).isPresent();
	}

	@Test
	void ca07_3_esquecer_uma_instancia_nao_mexe_em_outra() {
		long a = numero("b", "close");
		long c = numero("c", "close");
		qrcodeComPareamento(a, 1);
		qrcodeComPareamento(c, 2);
		estado.esquecer(num(a));
		assertThat(estado.qrAtual("b")).isEmpty();
		assertThat(estado.qrAtual("c")).hasValue(qrPng(2));
	}

	private void qrcodeComPareamento(long id, int n) {
		estado.marcarPareamento(id);
		qrcode(id, qrPng(n));
	}

	@Test
	void ca07_3_o_monotonico_de_teste_anda_com_o_relogio_e_nunca_volta() {
		long antes = relogioMonotonico();
		relogio.avancar(Duration.ofSeconds(30));
		assertThat(relogioMonotonico() - antes).isEqualTo(30_000_000_000L);
		relogio.definir(br.com.confirmia.assistente.base.teste.RelogioDeTeste.INICIO); // volta no calendario
		assertThat(relogioMonotonico() - antes).isEqualTo(30_000_000_000L); // o monotonico fica
	}

	private long relogioMonotonico() {
		return relogio.monotonico().nanos();
	}

	// port: test_ca35b_1_reiniciar_estado_limpa_origem_e_aviso_logado
	@Test
	void ca07_11_reiniciar_limpa_origem_e_aviso_logado() {
		long id = numero("b", "close");
		qrcode(id, qrPng(1)); // sem pareamento: sessao perdida, aviso logado
		assertThat(estado.sessaoPerdidaLogada("b")).isTrue();
		estado.reiniciar();
		assertThat(estado.sessaoPerdidaLogada("b")).isFalse();
		assertThat(estado.origemDoConnect("b")).isEmpty();
	}

	// port: test_ca35b_1_esquecer_limpa_origem_e_aviso_logado
	@Test
	void ca07_11_esquecer_limpa_origem_e_aviso_logado() {
		long id = numero("b", "close");
		qrcode(id, qrPng(1));
		assertThat(estado.sessaoPerdidaLogada("b")).isTrue();
		estado.esquecer(num(id));
		assertThat(estado.sessaoPerdidaLogada("b")).isFalse();
	}
}
