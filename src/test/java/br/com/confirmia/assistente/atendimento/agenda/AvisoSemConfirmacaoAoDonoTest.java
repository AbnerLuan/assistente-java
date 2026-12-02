package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** DG7.10: o aviso "sem confirmação" também vai aos telefones do dono (uma vez por dia e telefone), com ou sem grupo. */
class AvisoSemConfirmacaoAoDonoTest extends BaseDaConfirmacao {

	private static final String DONO = "5542977770001";

	@Autowired
	TelefonesDoDono telefones;

	@Test
	void sem_grupo_o_dono_recebe_uma_vez_ao_dia() {
		telefones.adicionar(DONO, null);
		compromisso("Ana Souza", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		for (int i = 0; i < 4; i++) {
			passarEVoltar(200);
		}
		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 30));
		laco.voltarEmCadaCliente();
		laco.voltarEmCadaCliente();
		var aoDono = enviadasAo(DONO + "@s.whatsapp.net");
		assertThat(aoDono).hasSize(1);
		assertThat(aoDono.getFirst()).startsWith("Ainda sem confirmação hoje:").contains("Ana Souza");
	}
}
