package br.com.confirmia.assistente.agenda.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.agenda.domain.MaquinaDeEstados.Acao;

/** CAG1.15 (unidade): a tabela completa de/para da máquina de estados. */
class MaquinaDeEstadosTest {

	private static final Map<Situacao, Map<Acao, Situacao>> TABELA = Map.of(
			Situacao.PENDENTE,
			Map.of(Acao.APROVAR, Situacao.MARCADO, Acao.REMARCAR, Situacao.PENDENTE, Acao.CANCELAR, Situacao.CANCELADO, Acao.EXPIRAR, Situacao.CANCELADO),
			Situacao.MARCADO,
			Map.of(Acao.CONFIRMAR, Situacao.CONFIRMADO, Acao.REMARCAR, Situacao.MARCADO, Acao.CANCELAR, Situacao.CANCELADO, Acao.ATENDIDO, Situacao.ATENDIDO,
					Acao.FALTOU, Situacao.FALTOU),
			Situacao.CONFIRMADO,
			Map.of(Acao.REMARCAR, Situacao.MARCADO, Acao.CANCELAR, Situacao.CANCELADO, Acao.ATENDIDO, Situacao.ATENDIDO, Acao.FALTOU, Situacao.FALTOU),
			Situacao.ATENDIDO, Map.of(Acao.FALTOU, Situacao.FALTOU),
			Situacao.FALTOU, Map.of(Acao.ATENDIDO, Situacao.ATENDIDO),
			Situacao.CANCELADO, Map.of());

	@Test
	void toda_combinacao_de_situacao_e_acao_segue_a_tabela() {
		for (Situacao de : Situacao.values()) {
			for (Acao acao : Acao.values()) {
				Situacao esperada = TABELA.get(de).get(acao);
				if (esperada == null) {
					assertThatThrownBy(() -> MaquinaDeEstados.transicao(de, acao)).as(de + " + " + acao).isInstanceOfSatisfying(ErroDaAgenda.class,
							e -> assertThat(e.codigo()).isEqualTo("transicao_invalida"));
				}
				else {
					assertThat(MaquinaDeEstados.transicao(de, acao)).as(de + " + " + acao).isEqualTo(esperada);
				}
			}
		}
	}

	@Test
	void atendido_e_falta_antes_do_inicio_so_valem_na_correcao() {
		assertThat(MaquinaDeEstados.exigeInicioPassado(Situacao.MARCADO, Acao.ATENDIDO)).isTrue();
		assertThat(MaquinaDeEstados.exigeInicioPassado(Situacao.CONFIRMADO, Acao.FALTOU)).isTrue();
		assertThat(MaquinaDeEstados.exigeInicioPassado(Situacao.FALTOU, Acao.ATENDIDO)).isFalse();
		assertThat(MaquinaDeEstados.exigeInicioPassado(Situacao.MARCADO, Acao.CANCELAR)).isFalse();
	}

	/** CAG3.10 (unidade): as ações da tela, com o nome da rota, saem da mesma tabela das transições; atendido e falta só com o início passado. */
	@Test
	void cag3_10_acoes_da_tela_por_situacao_e_pelo_inicio() {
		assertThat(MaquinaDeEstados.acoesDaTela(Situacao.PENDENTE, false)).containsExactly("aprovar", "mover", "cancelar");
		assertThat(MaquinaDeEstados.acoesDaTela(Situacao.PENDENTE, true)).containsExactly("aprovar", "mover", "cancelar");
		assertThat(MaquinaDeEstados.acoesDaTela(Situacao.MARCADO, false)).containsExactly("confirmar", "mover", "cancelar");
		assertThat(MaquinaDeEstados.acoesDaTela(Situacao.MARCADO, true)).containsExactly("confirmar", "mover", "cancelar", "atendido", "falta");
		assertThat(MaquinaDeEstados.acoesDaTela(Situacao.CONFIRMADO, false)).containsExactly("mover", "cancelar");
		assertThat(MaquinaDeEstados.acoesDaTela(Situacao.CONFIRMADO, true)).containsExactly("mover", "cancelar", "atendido", "falta");
		assertThat(MaquinaDeEstados.acoesDaTela(Situacao.ATENDIDO, true)).containsExactly("falta");
		assertThat(MaquinaDeEstados.acoesDaTela(Situacao.FALTOU, true)).containsExactly("atendido");
		assertThat(MaquinaDeEstados.acoesDaTela(Situacao.CANCELADO, true)).isEmpty();
	}
}
