package br.com.confirmia.assistente.base.equipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.PapelDaEquipe;

/** {@code equipe.membro} pelo repositório (spec F4, F4a, D4): sempre na camada, versão da sessão, um dono só, login único. */
class RepositorioDaEquipeTest {

	private BancoDaEquipe base;
	private RepositorioDaEquipe repositorio;

	@BeforeEach
	void montar() {
		base = new BancoDaEquipe();
		repositorio = base.repositorio;
	}

	@AfterEach
	void fechar() {
		base.close();
	}

	@Test
	void sem_membro_nada_e_achado() {
		assertThat(repositorio.dono()).isEmpty();
		assertThat(repositorio.porLogin("dono")).isEmpty();
		assertThat(repositorio.porId(1)).isEmpty();
	}

	@Test
	void criarDono_cria_um_so_e_o_papel_e_dono() {
		assertThat(repositorio.criarDono("dono", "Administrador", "hash-1")).isTrue();
		assertThat(repositorio.criarDono("dono2", "Outro", "hash-2")).as("um dono só por instalação").isFalse();
		var dono = repositorio.dono().orElseThrow();
		assertThat(dono.papel()).isEqualTo(PapelDaEquipe.DONO);
		assertThat(dono.ativo()).isTrue();
		assertThat(dono.versaoSessao()).isEqualTo(1);
		assertThat(repositorio.porLogin("dono2")).isEmpty();
		assertThat(repositorio.porId(dono.id())).contains(dono);
	}

	@Test
	void o_hash_nunca_aparece_no_toString() {
		repositorio.criarDono("dono", "Administrador", "hash-secreto-do-dono");
		assertThat(repositorio.dono().orElseThrow().toString()).doesNotContain("hash-secreto").doesNotContain("senha");
	}

	@Test
	void criarMembro_cria_equipe_com_troca_pendente_e_recusa_login_repetido() {
		long id = repositorio.criarMembro("bia", "Bia", "h");
		var bia = repositorio.porId(id).orElseThrow();
		assertThat(bia.papel()).isEqualTo(PapelDaEquipe.EQUIPE);
		assertThat(bia.trocarSenha()).isTrue();
		assertThatThrownBy(() -> repositorio.criarMembro("bia", "Outra", "h")).isInstanceOf(DuplicateKeyException.class);
	}

	@Test
	void trocarSenha_so_vale_com_a_versao_da_sessao_e_sobe_a_versao() {
		repositorio.criarDono("dono", "Administrador", "velho");
		long id = repositorio.dono().orElseThrow().id();
		assertThat(repositorio.senhaDe(id, 1)).contains("velho");
		assertThat(repositorio.senhaDe(id, 2)).isEmpty();
		assertThat(repositorio.trocarSenha(id, 2, "novo")).isFalse();
		assertThat(repositorio.trocarSenha(id, 1, "novo")).isTrue();
		assertThat(repositorio.trocarSenha(id, 1, "outro")).as("uma troca concorrente só ganha uma vez").isFalse();
		var dono = repositorio.dono().orElseThrow();
		assertThat(dono.senhaHash()).isEqualTo("novo");
		assertThat(dono.versaoSessao()).isEqualTo(2);
	}

	@Test
	void redefinirSenha_e_reativar_sobem_a_versao() {
		long id = repositorio.criarMembro("bia", "Bia", "h");
		assertThat(repositorio.redefinirSenha("bia", "h2")).isTrue();
		assertThat(repositorio.redefinirSenha("ninguem", "h2")).isFalse();
		base.comoSuperusuario("UPDATE equipe.membro SET ativo = false WHERE id = " + id);
		assertThat(repositorio.reativar("bia")).isTrue();
		var bia = repositorio.porId(id).orElseThrow();
		assertThat(bia.ativo()).isTrue();
		assertThat(bia.versaoSessao()).isEqualTo(3);
		assertThat(bia.senhaHash()).isEqualTo("h2");
		assertThat(repositorio.reativar("ninguem")).isFalse();
	}

	@Test
	void registrarLogin_grava_o_ultimo_login() {
		long id = repositorio.criarMembro("bia", "Bia", "h");
		assertThat(base.texto("SELECT ultimo_login_em FROM equipe.membro WHERE id = " + id)).isNull();
		repositorio.registrarLogin(id);
		assertThat(base.texto("SELECT ultimo_login_em IS NOT NULL FROM equipe.membro WHERE id = " + id)).isEqualTo("t");
	}

	@Test
	void o_repositorio_funciona_de_dentro_da_sessao_da_equipe_mas_nao_de_dentro_de_uma_sessao_de_cliente() {
		repositorio.criarDono("dono", "Administrador", "h");
		var sessao = br.com.confirmia.assistente.base.cliente.SessaoDaEquipe.propria(1, "dono", PapelDaEquipe.DONO);
		assertThat(ContextoDoCliente.daEquipe(sessao, new IdDoCliente(1), () -> repositorio.dono())).isPresent();
		assertThatThrownBy(() -> ContextoDoCliente.executar(new IdDoCliente(1), () -> repositorio.dono())).isInstanceOf(IllegalStateException.class);
	}
}
