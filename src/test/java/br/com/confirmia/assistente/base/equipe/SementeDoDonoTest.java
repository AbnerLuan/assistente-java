package br.com.confirmia.assistente.base.equipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;

import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;

/**
 * O dono nasce da ADMIN_PASSWORD na primeira subida (spec F4, F4a, D5, CAF4.4 e CAF4.5): cria uma vez, nunca redefine, falha com mensagem clara sem o valor do segredo,
 * sobe com dono inativo e grita o erro, recusa a colisão de login com um usuário do painel.
 */
@ExtendWith(OutputCaptureExtension.class)
class SementeDoDonoTest {

	private static final String SENHA = "senha-do-dono-sintetica-0001";
	private BancoDaEquipe base;

	@BeforeEach
	void montar() {
		// o profile de teste cala este logger (application-test.yml) e o estado do logback vale para a JVM inteira: estes testes conferem o aviso
		((ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("assistente.equipe.aviso")).setLevel(ch.qos.logback.classic.Level.WARN);
		base = new BancoDaEquipe();
	}

	@AfterEach
	void fechar() {
		base.close();
	}

	private SementeDoDono semente(String senha) {
		return semente(senha, new MockEnvironment());
	}

	private SementeDoDono semente(String senha, MockEnvironment ambiente) {
		var segredos = mock(Segredos.class);
		when(segredos.adminPassword()).thenReturn(senha);
		return new SementeDoDono(base.repositorio, segredos, ambiente);
	}

	@Test
	void caf4_4_sem_dono_e_com_a_senha_cria_o_dono_ativo_com_o_hash_da_senha() {
		semente(SENHA).semear();
		var dono = base.repositorio.dono().orElseThrow();
		assertThat(dono.login()).isEqualTo("dono");
		assertThat(dono.nome()).isEqualTo("Administrador");
		assertThat(dono.ativo()).isTrue();
		assertThat(dono.trocarSenha()).isFalse();
		assertThat(dono.versaoSessao()).isEqualTo(1);
		assertThat(SenhaScrypt.confere(SENHA, dono.senhaHash())).isTrue();
		assertThat(SenhaScrypt.confere(SENHA + "x", dono.senhaHash())).isFalse();
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("1");
	}

	@Test
	void caf4_4_a_senha_com_espacos_nas_pontas_vale_como_ela_e_o_login_do_dono_e_configuravel() {
		semente("  senha com espacos  ", new MockEnvironment().withProperty(SementeDoDono.CHAVE_DO_LOGIN, " Chefe ")).semear();
		var dono = base.repositorio.dono().orElseThrow();
		assertThat(dono.login()).isEqualTo("chefe");
		assertThat(SenhaScrypt.confere("  senha com espacos  ", dono.senhaHash())).as("o mesmo texto cru que o login comparava").isTrue();
		assertThat(SenhaScrypt.confere("senha com espacos", dono.senhaHash())).isFalse();
	}

	@Test
	void caf4_4_a_segunda_subida_nao_cria_outro_nem_muda_o_hash_e_so_loga_o_aviso(CapturedOutput saida) {
		semente(SENHA).semear();
		String hash = base.repositorio.dono().orElseThrow().senhaHash();
		semente("outra-senha-sintetica-0002").semear();
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("1");
		assertThat(base.repositorio.dono().orElseThrow().senhaHash()).isEqualTo(hash);
		assertThat(saida.getOut() + saida.getErr()).contains("A ADMIN_PASSWORD não é mais usada").doesNotContain(SENHA)
				.doesNotContain("outra-senha-sintetica-0002");
	}

	@Test
	void caf4_4_com_dono_e_sem_a_senha_nao_loga_o_aviso(CapturedOutput saida) {
		semente(SENHA).semear();
		semente(null).semear();
		assertThat(saida.getOut() + saida.getErr()).doesNotContain("não é mais usada");
	}

	@Test
	void caf4_4_duas_subidas_juntas_criam_um_so() throws Exception {
		var barreira = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(4)) {
			var futuros = new java.util.ArrayList<Future<?>>();
			for (int i = 0; i < 4; i++) {
				var semente = semente(SENHA);
				futuros.add(pool.submit(() -> {
					barreira.await();
					semente.semear();
					return null;
				}));
			}
			barreira.countDown();
			for (var futuro : futuros) {
				futuro.get();
			}
		}
		assertThat(base.texto("SELECT count(*) FROM equipe.membro WHERE papel = 'dono'")).isEqualTo("1");
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", "   ", "\t\n"})
	void caf4_5_sem_dono_e_sem_a_senha_a_subida_falha_com_mensagem_clara_e_sem_valor(String senha) {
		assertThatThrownBy(() -> semente(senha).semear()).isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_PASSWORD")
				.hasMessageContaining("Não há dono");
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("0");
	}

	@Test
	void caf4_5_com_dono_e_sem_a_senha_a_aplicacao_sobe() {
		semente(SENHA).semear();
		assertThatCode(() -> semente(null).semear()).doesNotThrowAnyException();
		assertThatCode(() -> semente("   ").semear()).doesNotThrowAnyException();
	}

	@Test
	void caf4_5_com_dono_inativo_sobe_e_loga_um_erro_que_aponta_a_cli(CapturedOutput saida) {
		semente(SENHA).semear();
		base.comoSuperusuario("UPDATE equipe.membro SET ativo = false");
		assertThatCode(() -> semente(null).semear()).doesNotThrowAnyException();
		String log = saida.getOut() + saida.getErr();
		assertThat(log).contains("ERROR").contains("equipe.sh").contains("reativar");
		assertThat(base.repositorio.dono().orElseThrow().ativo()).as("a semente não reativa sozinha").isFalse();
	}

	@Test
	void caf4_5_login_do_dono_igual_ao_de_um_usuario_do_painel_a_subida_falha_com_mensagem_clara() {
		base.comoSuperusuario("INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em, tenant_id) "
				+ "VALUES ('dono', 'Um usuário', 'x', now(), now(), 1)");
		assertThatThrownBy(() -> semente(SENHA).semear()).isInstanceOf(IllegalStateException.class).hasMessageContaining("usuário do painel")
				.hasMessageContaining("login").hasMessageNotContaining(SENHA);
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("0");
	}

	@Test
	void caf4_5_login_do_dono_igual_ao_de_outro_membro_da_equipe_falha_com_mensagem_clara() {
		base.comoSuperusuario(
				"INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) VALUES ('dono', 'Outro', 'x', 'equipe', now(), now())");
		assertThatThrownBy(() -> semente(SENHA).semear()).isInstanceOf(IllegalStateException.class).hasMessageContaining("outro membro da equipe");
	}

	@ParameterizedTest
	@ValueSource(strings = {"ab", "com espaco", "Maiúscula", "master", "MASTER", "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"})
	void o_login_configurado_invalido_ou_reservado_falha(String login) {
		assertThatThrownBy(() -> semente(SENHA, new MockEnvironment().withProperty(SementeDoDono.CHAVE_DO_LOGIN, login)).semear())
				.isInstanceOf(IllegalStateException.class).hasMessageContaining(SementeDoDono.CHAVE_DO_LOGIN);
	}
}
