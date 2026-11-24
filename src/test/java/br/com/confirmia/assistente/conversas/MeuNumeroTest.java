package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.config.Perfil;

/**
 * CAF1a.8: {@code meuJid()} saiu do {@code HistoricoMigrado} com o mesmo comportamento: o jid do dono (MEU_NUMERO) no PESSOAL, null sem a
 * variável e sempre null no ATENDIMENTO. A Central usa (DestinoDaRotina e PermissaoDaCentral).
 */
class MeuNumeroTest {

	private static Perfil perfil(boolean atendimento) {
		var perfil = mock(Perfil.class);
		when(perfil.atendimento()).thenReturn(atendimento);
		return perfil;
	}

	@Test
	void caf1a_8_no_pessoal_com_meu_numero_o_jid_e_o_numero_com_o_dominio_do_whatsapp() {
		assertThat(new MeuNumero(perfil(false), "5500000000001").meuJid()).isEqualTo("5500000000001@s.whatsapp.net");
	}

	@Test
	void caf1a_8_o_numero_e_aparado_como_antes() {
		assertThat(new MeuNumero(perfil(false), "  5500000000001 \n").meuJid()).isEqualTo("5500000000001@s.whatsapp.net");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "   ", "\t\n"})
	void caf1a_8_no_pessoal_sem_meu_numero_o_jid_e_nulo_e_a_aplicacao_sobe(String numero) {
		assertThat(new MeuNumero(perfil(false), numero).meuJid()).isNull();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"5500000000001", " 5500000000001 "})
	void caf1a_8_no_atendimento_nunca_ha_dono(String numero) {
		assertThat(new MeuNumero(perfil(true), numero).meuJid()).isNull();
	}
}
