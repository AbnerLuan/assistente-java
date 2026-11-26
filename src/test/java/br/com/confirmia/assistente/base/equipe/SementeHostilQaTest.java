package br.com.confirmia.assistente.base.equipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;

import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;

/**
 * QA da F4a (CAF4.4): a semente do dono com senhas hostis (a ADMIN_PASSWORD de antes era comparada byte a byte, então o hash tem de ser do texto cru, sem
 * normalizar nem cortar), a corrida de muitas subidas com senhas diferentes e a colisão com usuário de outro cliente.
 */
@ExtendWith(OutputCaptureExtension.class)
class SementeHostilQaTest {

	private BancoDaEquipe base;

	@BeforeEach
	void montar() {
		base = new BancoDaEquipe();
	}

	@AfterEach
	void fechar() {
		base.close();
	}

	private SementeDoDono semente(String senha) {
		var segredos = mock(Segredos.class);
		when(segredos.adminPassword()).thenReturn(senha);
		return new SementeDoDono(base.repositorio, segredos, new MockEnvironment());
	}

	static Stream<String> senhas() {
		String nfc = "Caf\u00e9-Senha-Composta-01";
		return Stream.of(nfc, Normalizer.normalize(nfc, Normalizer.Form.NFD), "\uD83D\uDD10emoji-\uD83D\uDE00-01", "  com espacos nas pontas  ",
				"\ttab e espaco\t ",
				"aspas\"duplas'simples`crase`", "$HOME$(id)${X}\\n\\\\", "x".repeat(200), "y".repeat(10_000), "com-cr\r", "com-cr-lf\r\n-no-meio",
				"\u00a0nbsp-01",
				"a\u0000nul-no-meio-01");
	}

	@ParameterizedTest
	@MethodSource("senhas")
	void caf4_4_o_hash_do_dono_e_o_do_texto_cru_e_so_dele(String senha, CapturedOutput log) {
		semente(senha).semear();
		var dono = base.repositorio.dono().orElseThrow();
		assertThat(SenhaScrypt.confere(senha, dono.senhaHash())).isTrue();
		String alternativa = Normalizer.normalize(senha, Normalizer.Form.NFC).equals(senha) ? Normalizer.normalize(senha, Normalizer.Form.NFD)
				: Normalizer.normalize(senha, Normalizer.Form.NFC);
		if (!alternativa.equals(senha)) {
			assertThat(SenhaScrypt.confere(alternativa, dono.senhaHash())).as("a outra forma Unicode não pode entrar").isFalse();
		}
		assertThat(SenhaScrypt.confere(senha + " ", dono.senhaHash())).isFalse();
		assertThat(SenhaScrypt.confere(" " + senha, dono.senhaHash())).isFalse();
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("1");
		assertThat(log.getAll()).doesNotContain(senha.length() > 12 ? senha : "\u0000\u0000");
		assertThat(base.texto("SELECT senha_hash FROM equipe.membro")).doesNotContain(senha.length() > 12 ? senha : "\u0000\u0000");
	}

	@Test
	void caf4_4_muitas_subidas_juntas_com_senhas_diferentes_criam_um_dono_so_e_nenhuma_falha() throws Exception {
		int n = 8;
		var senhas = new ArrayList<String>();
		for (int i = 0; i < n; i++) {
			senhas.add("senha-da-subida-numero-" + i + "-sintetica");
		}
		var pool = Executors.newFixedThreadPool(n);
		try {
			var largada = new CountDownLatch(1);
			var futuros = new ArrayList<java.util.concurrent.Future<Void>>();
			for (String senha : senhas) {
				futuros.add(pool.submit(() -> {
					largada.await();
					semente(senha).semear();
					return null;
				}));
			}
			largada.countDown();
			for (var f : futuros) {
				f.get();
			}
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("1");
		var dono = base.repositorio.dono().orElseThrow();
		List<String> quemBate = senhas.stream().filter(s -> SenhaScrypt.confere(s, dono.senhaHash())).toList();
		assertThat(quemBate).as("o hash do dono é o de exatamente uma das senhas, nunca uma mistura").hasSize(1);
		// uma subida depois, com qualquer outra senha, não muda nada
		semente("senha-que-chegou-depois-0001").semear();
		assertThat(base.repositorio.dono().orElseThrow().senhaHash()).isEqualTo(dono.senhaHash());
	}

	@Test
	void caf4_5_login_do_dono_igual_ao_de_usuario_de_outro_cliente_a_subida_falha_sem_vazar_a_senha_e_nao_cria_membro(CapturedOutput log) {
		base.comoSuperusuario("INSERT INTO cliente (id, nome) VALUES (2, 'B')",
				"INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em, tenant_id) VALUES ('dono', 'Dono de B', 'x', now(), now(), 2)");
		String senha = "senha-sintetica-que-nao-pode-vazar-01";
		assertThatThrownBy(() -> semente(senha).semear()).isInstanceOf(IllegalStateException.class).hasMessageContaining("já é de um usuário do painel")
				.satisfies(e -> assertThat(String.valueOf(e.getMessage()) + e.getCause()).doesNotContain(senha));
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("0");
		assertThat(log.getAll()).doesNotContain(senha);
	}

	@Test
	void caf4_4_dono_inativo_com_outra_admin_password_nao_cria_segundo_dono_nem_reativa() {
		semente("senha-original-do-dono-0001").semear();
		base.comoSuperusuario("UPDATE equipe.membro SET ativo = false");
		var antes = base.repositorio.dono().orElseThrow();
		semente("outra-senha-no-ambiente-0002").semear();
		var depois = base.repositorio.dono().orElseThrow();
		assertThat(depois.ativo()).isFalse();
		assertThat(depois.senhaHash()).isEqualTo(antes.senhaHash());
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("1");
	}
}
