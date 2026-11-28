package br.com.confirmia.assistente.base.avisos;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * Spec J, D1: o e-mail ao responsável 3 dias antes do fim do teste (CAJ.2 a CAJ.9). Relógio fixo, carteiro falso, nada na rede, só endereços de exemplo.test.
 */
@ExtendWith(OutputCaptureExtension.class)
class AvisoDoFimDoTesteTest extends BaseDosAvisos {

	@Autowired
	AvisoDoFimDoTeste aviso;

	/** A volta numa thread sem cliente, como o laço de fundo (o teste roda ligado ao cliente 1). */
	private PercursoDosClientes.Resultado volta() {
		return ForaDoContexto.chamar(aviso::volta);
	}

	/** Cliente 2 aprovado em 01/10 (sem data de fim na assinatura): o dia 30 é 30/10 e o aviso sai em 27/10. */
	private void clienteEmTeste(long cliente, String email) {
		clienteComResponsavel(cliente, "ativo", email);
		aprovadoEm(cliente, "2026-10-01T10:00:00-03:00");
	}

	@Test
	void caj2_no_dia_do_aviso_as_9h_sai_um_email_ao_responsavel_com_data_o_que_acontece_depois_e_os_links() {
		clienteComResponsavel(2, "ativo", "ana@exemplo.test");
		aprovadoEm(2, "2026-10-01T10:00:00-03:00");
		assinatura(2, "teste", "2026-10-02T10:00:00-03:00", "2026-10-30T12:00:00-03:00");

		var resultado = volta();

		assertThat(resultado.falhas()).isZero();
		assertThat(carteiro.enviados()).hasSize(1);
		var email = carteiro.ultimo();
		assertThat(email.para()).isEqualTo("ana@exemplo.test");
		assertThat(email.chaveDeIdempotencia()).isEqualTo("fim-do-teste:2");
		assertThat(email.texto()).contains("30/10/2026").contains("31/10/2026").contains("7 dias")
				.contains("https://app.deuretorno.com.br/admin/login").contains("https://app.deuretorno.com.br/api/conta/termos/termo-do-teste/1");
		assertThat(email.html()).contains("30/10/2026").contains("/api/conta/termos/termo-do-teste/1");
		assertThat(avisosGravados(2)).isEqualTo(1);
	}

	@Test
	void caj2_o_destinatario_e_o_usuario_de_menor_id_e_nunca_o_segundo() {
		clienteEmTeste(2, "ana@exemplo.test");
		volta();
		assertThat(carteiro.enviados()).extracting(e -> e.para()).containsExactly("ana@exemplo.test");
	}

	@Test
	void caj3_sem_data_de_fim_na_assinatura_o_fim_e_o_inicio_mais_29_dias() {
		clienteEmTeste(2, "ana@exemplo.test");
		volta();
		assertThat(carteiro.enviados()).hasSize(1);
		assertThat(carteiro.ultimo().texto()).contains("30/10/2026");
	}

	@Test
	void caj4_so_no_dia_em_que_faltam_3_dias_e_so_a_partir_das_9h() {
		clienteEmTeste(2, "ana@exemplo.test");
		for (LocalDateTime momento : new LocalDateTime[]{LocalDateTime.of(2026, 10, 27, 8, 59), LocalDateTime.of(2026, 10, 26, 9, 0),
				LocalDateTime.of(2026, 10, 28, 9, 0), LocalDateTime.of(2026, 10, 31, 12, 0), LocalDateTime.of(2026, 10, 1, 10, 0)}) {
			relogio.definir(momento);
			volta();
			assertThat(carteiro.enviados()).as(momento.toString()).isEmpty();
		}
		// atrasada no mesmo dia (a aplicação estava fora às 9h): sai na primeira volta depois das 9h
		relogio.definir(LocalDateTime.of(2026, 10, 27, 15, 40));
		volta();
		assertThat(carteiro.enviados()).hasSize(1);
	}

	@Test
	void caj5_duas_voltas_enviam_um_so_e_a_linha_fica() {
		clienteEmTeste(2, "ana@exemplo.test");
		volta();
		relogio.avancar(java.time.Duration.ofMinutes(5));
		volta();
		assertThat(carteiro.enviados()).hasSize(1);
		assertThat(avisosGravados(2)).isEqualTo(1);
	}

	@Test
	void caj5_duas_voltas_ao_mesmo_tempo_enviam_um_so() throws Exception {
		clienteEmTeste(2, "ana@exemplo.test");
		var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
		try {
			var inicio = new java.util.concurrent.CountDownLatch(1);
			var a = pool.submit(() -> {
				inicio.await();
				return volta();
			});
			var b = pool.submit(() -> {
				inicio.await();
				return volta();
			});
			inicio.countDown();
			a.get();
			b.get();
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(carteiro.enviados()).hasSize(1);
		assertThat(avisosGravados(2)).isEqualTo(1);
	}

	@Test
	void caj6_instalacao_suspenso_encerrado_pendente_e_sem_inicio_de_teste_nao_recebem() {
		clienteComResponsavel(3, "suspenso", "suspenso@exemplo.test");
		clienteComResponsavel(4, "encerrado", "encerrado@exemplo.test");
		clienteComResponsavel(5, "pendente", "pendente@exemplo.test");
		clienteComResponsavel(6, "ativo", "semteste@exemplo.test");
		for (long c : new long[]{3, 4, 5}) {
			aprovadoEm(c, "2026-10-01T10:00:00-03:00");
		}
		// a instalação (cliente 1) também tem aprovação, e nunca é uma clínica em teste
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(1,
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (100, 'instalacao@exemplo.test', 'Instalacao', 'x', false, now(), now())");
		aprovadoEm(1, "2026-10-01T10:00:00-03:00");
		clienteEmTeste(2, "ana@exemplo.test");

		volta();

		assertThat(carteiro.enviados()).extracting(e -> e.para()).containsExactly("ana@exemplo.test");
		assertThat(avisosGravados(1) + avisosGravados(3) + avisosGravados(4) + avisosGravados(5) + avisosGravados(6)).isZero();
	}

	@Test
	void caj7_a_falha_de_um_cliente_nao_para_o_outro_solta_a_reserva_e_a_volta_seguinte_envia() {
		clienteEmTeste(2, "ana@exemplo.test");
		clienteEmTeste(3, "bia@exemplo.test");
		carteiro.falharPara("ana@exemplo.test");

		var resultado = volta();

		assertThat(resultado.falhas()).isEqualTo(1);
		assertThat(carteiro.enviados()).extracting(e -> e.para()).containsExactly("bia@exemplo.test");
		assertThat(avisosGravados(2)).as("a reserva do que falhou foi solta").isZero();
		assertThat(avisosGravados(3)).isEqualTo(1);

		carteiro.liberar();
		relogio.avancar(java.time.Duration.ofMinutes(5));
		volta();

		assertThat(carteiro.enviados()).extracting(e -> e.para()).containsExactly("bia@exemplo.test", "ana@exemplo.test");
		assertThat(avisosGravados(2)).isEqualTo(1);
	}

	@Test
	void caj8_carteiro_desligado_ou_sem_cota_nao_reserva_nada_nem_lanca_e_ao_voltar_o_mesmo_dia_envia() {
		clienteEmTeste(2, "ana@exemplo.test");
		carteiro.desligar();

		var resultado = volta();

		assertThat(resultado.falhas()).isZero();
		assertThat(avisosGravados(2)).isZero();
		carteiro.zerar();
		relogio.avancar(java.time.Duration.ofHours(2));
		volta();
		assertThat(carteiro.enviados()).hasSize(1);
	}

	@Test
	void caj9_o_log_nao_traz_o_email_e_login_que_nao_e_email_nao_gera_envio(CapturedOutput saida) {
		clienteEmTeste(2, "ana@exemplo.test");
		clienteEmTeste(3, "sem-arroba");

		volta();

		assertThat(carteiro.enviados()).extracting(e -> e.para()).containsExactly("ana@exemplo.test");
		assertThat(avisosGravados(3)).isZero();
		assertThat(saida.getAll()).doesNotContain("ana@exemplo.test").doesNotContain("sem-arroba");
	}

	@Test
	void j3_o_responsavel_e_o_de_menor_id_ativo_com_atendimento_exclusao_editar_como_no_painel() {
		clienteEmTeste(2, "ana@exemplo.test");
		// o de menor id é inativo; o seguinte (201) não tem a permissão; o terceiro, sim
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE painel_usuario SET ativo = false WHERE id = 200",
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (202, 'terceiro@exemplo.test', 'T', 'x', false, now(), now())",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (202, 'atendimento_exclusao', 'editar')",
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (203, 'quarto@exemplo.test', 'Q', 'x', false, now(), now())",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (203, 'atendimento_exclusao', 'editar')");

		volta();

		assertThat(carteiro.enviados()).extracting(e -> e.para()).containsExactly("terceiro@exemplo.test");
	}

	@Test
	void j3_sem_nenhum_responsavel_ativo_nada_e_enviado_nem_reservado() {
		clienteEmTeste(2, "ana@exemplo.test");
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(2, "DELETE FROM painel_permissao WHERE usuario_id = 200");

		var resultado = volta();

		assertThat(resultado.falhas()).isZero();
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(avisosGravados(2)).isZero();
	}

	@Test
	void j4_assinatura_so_cancelada_usa_inicio_mais_29_e_nao_o_teste_ate_dela() {
		clienteComResponsavel(2, "ativo", "ana@exemplo.test");
		assinatura(2, "cancelada", "2026-10-01T10:00:00-03:00", "2026-12-31T12:00:00-03:00");

		volta();

		assertThat(carteiro.enviados()).hasSize(1);
		assertThat(carteiro.ultimo().texto()).contains("30/10/2026");
	}
}
