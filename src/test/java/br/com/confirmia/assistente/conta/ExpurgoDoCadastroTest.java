package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.base.teste.BaseDoCadastro;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/** Spec C, C2, D19: o expurgo apaga pré-cadastro não verificado em 48 h, códigos 7 dias depois de usados ou vencidos e tentativas em 24 h (as de e-mail enviado, em 35 dias). */
class ExpurgoDoCadastroTest extends BaseDoCadastro {

	@Autowired
	private java.util.List<ParteDoExpurgo> partes;

	private void expurgar() {
		var parte = partes.stream().filter(p -> p.mensagemDeFalha().contains("cadastro")).findFirst().orElseThrow();
		assertThat(parte.daCamada()).isTrue();
		ForaDoContexto.chamar(() -> parte.expurgar());
	}

	@Test
	void d19_apaga_o_que_venceu_e_guarda_o_que_ainda_vale() {
		cadastrar("velho@clinica.com.br");
		relogio.avancar(Duration.ofHours(47));
		cadastrar("novo@clinica.com.br");
		expurgar();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro")).as("nenhum venceu ainda").isEqualTo(2L);
		relogio.avancar(Duration.ofHours(2));
		expurgar();
		assertThat(escalarNaCamada(String.class, "SELECT email FROM equipe.cadastro")).isEqualTo("novo@clinica.com.br");
		// o código do pré-cadastro apagado vai junto (cascata); o do novo fica
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo")).isEqualTo(1L);
		// as tentativas: as de taxa em 24 h, as de e-mail enviado em 35 dias
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo = 'cadastro_ip'"))
				.as("só a do pré-cadastro novo, de 2 h atrás").isEqualTo(1L);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo = 'email_enviado'")).isEqualTo(2L);
		relogio.avancar(Duration.ofDays(36));
		expurgar();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa")).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro")).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo")).isZero();
	}

	@Test
	void d19_codigo_usado_some_7_dias_depois_e_a_conta_criada_nao_e_tocada() {
		cadastrar("ana@clinica.com.br");
		assertThat(status(verificar(carteiro.tokenDoUltimo()))).isEqualTo(200);
		relogio.avancar(Duration.ofDays(6));
		expurgar();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo")).isEqualTo(1L);
		relogio.avancar(Duration.ofDays(2));
		expurgar();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo")).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ativacao")).isEqualTo(1L);
		assertThat(clientesPendentes()).isEqualTo(1);
	}
}
