package br.com.confirmia.assistente.base.equipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * A conferência do dono na subida (spec X, CAX.3): sem a {@code ADMIN_PASSWORD} a semente não cria nem redefine nada; a subida nunca falha por causa do dono. Com dono
 * ativo fica quieta; sem dono ou com dono inativo grita o erro (e a aplicação sobe).
 */
@ExtendWith(OutputCaptureExtension.class)
class SementeDoDonoTest {

	private static final String HASH = "scrypt$16384$8$1$AQIDBAUGBwgJCgsMDQ4PEA==$YhHCjuDqrsFWqvK5aBStudLELmXFQGmaTuEiEhOXfpA=";
	private BancoDaEquipe base;

	@BeforeEach
	void montar() {
		base = new BancoDaEquipe();
	}

	@AfterEach
	void fechar() {
		base.close();
	}

	private SementeDoDono semente() {
		return new SementeDoDono(base.repositorio);
	}

	private void criarDono() {
		base.repositorio.criarDono("dono", "Administrador", HASH);
	}

	@Test
	void cax3_com_dono_ativo_nao_cria_nem_muda_nada_e_nao_loga_erro(CapturedOutput saida) {
		criarDono();
		assertThatCode(() -> semente().conferir()).doesNotThrowAnyException();
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("1");
		assertThat(base.repositorio.dono().orElseThrow().senhaHash()).isEqualTo(HASH);
		assertThat(saida.getOut() + saida.getErr()).doesNotContain("ERROR");
	}

	@Test
	void cax3_sem_dono_a_subida_nao_falha_nao_cria_o_dono_e_loga_o_erro(CapturedOutput saida) {
		assertThatCode(() -> semente().conferir()).doesNotThrowAnyException();
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("0");
		assertThat(saida.getOut() + saida.getErr()).contains("ERROR").contains("Não há dono da equipe");
	}

	@Test
	void cax3_com_dono_inativo_sobe_e_loga_um_erro_que_aponta_a_cli(CapturedOutput saida) {
		criarDono();
		base.comoSuperusuario("UPDATE equipe.membro SET ativo = false");
		assertThatCode(() -> semente().conferir()).doesNotThrowAnyException();
		String log = saida.getOut() + saida.getErr();
		assertThat(log).contains("ERROR").contains("equipe.sh").contains("reativar");
		assertThat(base.repositorio.dono().orElseThrow().ativo()).as("a conferência não reativa sozinha").isFalse();
		assertThat(base.repositorio.dono().orElseThrow().senhaHash()).isEqualTo(HASH);
	}
}
