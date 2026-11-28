package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * A trava do {@code naCamadaDoProprioAcesso} (spec Suporte, S3): só a sessão de acesso da equipe abre a camada por ele. Sessão de cliente, membro na instalação dele,
 * contexto sem equipe e ausência de contexto recebem {@link IllegalStateException}; a sessão de acesso entra na camada.
 */
class ProprioAcessoNoContextoTest {

	private static final IdDoCliente A = new IdDoCliente(1);
	private static final SessaoDaEquipe MEMBRO = SessaoDaEquipe.propria(7, "ana", PapelDaEquipe.EQUIPE);
	private static final SessaoDaEquipe COM_ACESSO = new SessaoDaEquipe(7, "ana", PapelDaEquipe.EQUIPE, 3L, ModoDeAcesso.VER);

	@Test
	void sem_contexto_recusa() {
		assertThatThrownBy(() -> ContextoDoCliente.naCamadaDoProprioAcesso(() -> "x")).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void sessao_de_cliente_recusa() {
		assertThatThrownBy(() -> ContextoDoCliente.executar(A, () -> ContextoDoCliente.naCamadaDoProprioAcesso(() -> "x")))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void membro_na_instalacao_dele_recusa() {
		assertThatThrownBy(() -> ContextoDoCliente.daEquipe(MEMBRO, A, () -> ContextoDoCliente.naCamadaDoProprioAcesso(() -> "x")))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void dentro_da_camada_ja_aberta_recusa() {
		assertThatThrownBy(() -> ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.naCamadaDoProprioAcesso(() -> "x")))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void sessao_de_acesso_abre_a_camada_com_a_mesma_equipe() {
		var visto = ContextoDoCliente.daEquipe(COM_ACESSO, A, () -> ContextoDoCliente.naCamadaDoProprioAcesso(() -> ContextoDoCliente.equipe().orElseThrow()));
		assertThat(visto).isEqualTo(COM_ACESSO);
	}
}
