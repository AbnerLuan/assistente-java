package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAV.11: a auditoria do "antes" na mesma transação da troca; falha nela desfaz a troca.
 */
@TestPropertySource(properties = {"assistente.modelo-de-nicho.ativo=true", "assistente.retomada.ativo=true"})
@Timeout(300)
class AuditoriaDoAntesTest extends BaseDoNicho {

	@BeforeEach
	void preparar() {
		numeroComoNovo(numA);
	}

	@Test
	void VE_CAV11_falha_na_auditoria_do_antes_desfaz_a_troca() {
		config(numA, "ia_instrucoes", "Instruções da clínica.");
		PostgresDeTeste.gatilho("trava_antes_ve", "BEFORE INSERT", "painel_auditoria", "NEW.rota LIKE '%#antes'", "auditoria travou");
		try {
			try {
				var r = aplicar(numA, "{\"nicho\":\"estetica\",\"sobrescrever\":true}");
				assertThat(status(r)).isGreaterThanOrEqualTo(500);
			}
			catch (IllegalStateException propagada) {
				assertThat(propagada).hasMessageContaining("auditoria travou");
			}
		}
		finally {
			PostgresDeTeste.removerGatilho("trava_antes_ve");
		}
		var linha = linhaDaConfig(numA);
		assertThat(linha.get("nicho")).isNull();
		assertThat(linha.get("ia_instrucoes")).isEqualTo("Instruções da clínica.");
	}
}
