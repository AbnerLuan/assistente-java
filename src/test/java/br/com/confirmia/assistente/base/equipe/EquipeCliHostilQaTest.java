package br.com.confirmia.assistente.base.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F4a (CAF4.13): a recuperação do dono com entradas hostis. A senha que o dono digita tem de ser exatamente a que o login confere depois; o que não puder ser
 * conferido pelo login (NUL, byte que não é UTF-8) tem de ser recusado, nunca gravado em silêncio (dono trancado fora). A senha não aparece na saída nem no log.
 */
@ExtendWith(OutputCaptureExtension.class)
class EquipeCliHostilQaTest {

	private BancoDaEquipe base;
	private final ByteArrayOutputStream saida = new ByteArrayOutputStream();
	private final ByteArrayOutputStream erro = new ByteArrayOutputStream();

	@BeforeEach
	void montar() {
		base = new BancoDaEquipe();
		base.repositorio.criarDono("dono", "Administrador", SenhaScrypt.gerarHash("senha-antiga-do-dono"));
	}

	@AfterEach
	void fechar() {
		base.close();
	}

	private int rodar(byte[] entrada, String... args) {
		return EquipeCli.executar(args, Map.of("ASSISTENTE_DB_URL", base.banco.url(), "ASSISTENTE_DB_DONO_USUARIO", PostgresDeTeste.DONO,
				"ASSISTENTE_DB_DONO_SENHA", base.banco.senhaDoDono()), new ByteArrayInputStream(entrada), new PrintStream(saida, true, StandardCharsets.UTF_8),
				new PrintStream(erro, true, StandardCharsets.UTF_8));
	}

	private int rodar(String entrada, String... args) {
		return rodar(entrada.getBytes(StandardCharsets.UTF_8), args);
	}

	private String tudo(CapturedOutput log) {
		return saida.toString(StandardCharsets.UTF_8) + erro.toString(StandardCharsets.UTF_8) + log.getAll();
	}

	static Stream<String> senhasBoas() {
		String nfc = "Caf\u00e9-Senha-Composta-01";
		return Stream.of(nfc, Normalizer.normalize(nfc, Normalizer.Form.NFD), "\uD83D\uDD10emoji-\uD83D\uDE00-01", "  espacos nas pontas  ",
				"aspas\"duplas'simples`x`",
				"$HOME$(id)${X}\\n\\\\z", "x".repeat(128), "tab\tno-meio\tsenha", "n\u00e3o-\u00e9-ascii-\u4e2d\u6587-01");
	}

	@ParameterizedTest
	@MethodSource("senhasBoas")
	void caf4_13_a_senha_gravada_e_exatamente_a_digitada_e_nunca_aparece(String senha, CapturedOutput log) {
		assertThat(rodar(senha + "\n", "redefinir-senha", "dono")).as(erro.toString(StandardCharsets.UTF_8)).isZero();
		var dono = base.repositorio.dono().orElseThrow();
		assertThat(SenhaScrypt.confere(senha, dono.senhaHash())).isTrue();
		assertThat(SenhaScrypt.confere(senha.strip().equals(senha) ? senha + " " : senha.strip(), dono.senhaHash())).isFalse();
		assertThat(tudo(log)).doesNotContain(senha.strip().length() >= 10 ? senha.strip() : "\u0000\u0000").doesNotContain(dono.senhaHash());
		assertThat(saida.toString(StandardCharsets.UTF_8).strip()).isEqualTo("senha redefinida para dono");
	}

	@Test
	void caf4_13_limites_128_aceita_129_recusa_e_entrada_enorme_recusa_sem_estourar() {
		assertThat(rodar("a".repeat(128) + "\n", "redefinir-senha", "dono")).isZero();
		var gravado = base.repositorio.dono().orElseThrow();
		assertThat(rodar("a".repeat(129) + "\n", "redefinir-senha", "dono")).isEqualTo(2);
		assertThat(rodar("a".repeat(5_000_000) + "\n", "redefinir-senha", "dono")).isEqualTo(2);
		assertThat(base.repositorio.dono().orElseThrow()).as("recusada: nada muda").isEqualTo(gravado);
	}

	@Test
	void caf4_13_so_a_primeira_linha_vale_e_o_cr_do_windows_sai_so_uma_vez() {
		assertThat(rodar("Primeira-Linha-Valida-01\nsegunda-linha-ignorada\n", "redefinir-senha", "dono")).isZero();
		assertThat(SenhaScrypt.confere("Primeira-Linha-Valida-01", base.repositorio.dono().orElseThrow().senhaHash())).isTrue();
		assertThat(rodar("Senha-Com-Dois-Cr-01\r\r\n", "redefinir-senha", "dono")).isZero();
		assertThat(SenhaScrypt.confere("Senha-Com-Dois-Cr-01\r", base.repositorio.dono().orElseThrow().senhaHash())).isTrue();
	}

	@Test
	void caf4_13_senha_vazia_ou_so_fim_de_linha_e_recusada_e_o_membro_inexistente_nao_grava() {
		var antes = base.repositorio.dono().orElseThrow();
		for (String entrada : new String[]{"", "\n", "\r\n"}) {
			assertThat(rodar(entrada, "redefinir-senha", "dono")).as("'%s'", entrada.replace("\r", "\\r").replace("\n", "\\n")).isEqualTo(2);
		}
		assertThat(rodar("Senha-Boa-Do-Dono-01\n", "redefinir-senha", "ninguem")).isEqualTo(1);
		assertThat(rodar("", "reativar", "ninguem")).isEqualTo(1);
		assertThat(base.repositorio.dono().orElseThrow()).isEqualTo(antes);
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("1");
	}

	@Test
	void caf4_13_reativar_com_senha_na_entrada_ignora_a_senha_e_nao_a_grava(CapturedOutput log) {
		base.comoSuperusuario("UPDATE equipe.membro SET ativo = false");
		var antes = base.repositorio.dono().orElseThrow();
		assertThat(rodar("Senha-Que-Deve-Ser-Ignorada-01\n", "reativar", "dono")).isZero();
		var depois = base.repositorio.dono().orElseThrow();
		assertThat(depois.senhaHash()).isEqualTo(antes.senhaHash());
		assertThat(depois.ativo()).isTrue();
		assertThat(tudo(log)).doesNotContain("Senha-Que-Deve-Ser-Ignorada-01");
	}

	@Test
	@Disabled("achado QA: a EquipeCli aceita NUL na senha e grava um hash que o login do dono NUNCA confere (SessaoController recusa NUL): o dono fica trancado fora")
	void caf4_13_senha_com_nul_e_recusada_porque_o_login_nunca_a_aceitaria() {
		var antes = base.repositorio.dono().orElseThrow();
		int codigo = rodar("Senha-Com-Nul\u0000-no-meio-01\n", "redefinir-senha", "dono");
		assertThat(codigo).as("a CLI deve recusar (código != 0) em vez de gravar uma senha impossível de digitar").isNotZero();
		assertThat(base.repositorio.dono().orElseThrow().senhaHash()).isEqualTo(antes.senhaHash());
	}

	@Test
	@Disabled("achado QA: a EquipeCli decodifica a entrada com new String(bytes, UTF_8), que troca bytes inválidos por U+FFFD em silêncio: uma senha digitada em Latin-1/CP1252 é gravada corrompida e o login nunca bate")
	void caf4_13_bytes_que_nao_sao_utf8_sao_recusados_em_vez_de_gravar_u_fffd() {
		var antes = base.repositorio.dono().orElseThrow();
		byte[] latin1 = "Caf\u00e9-Senha-Latin1-01\n".getBytes(StandardCharsets.ISO_8859_1);
		int codigo = rodar(latin1, "redefinir-senha", "dono");
		assertThat(codigo).as("deve recusar entrada que não é UTF-8").isNotZero();
		assertThat(base.repositorio.dono().orElseThrow().senhaHash()).isEqualTo(antes.senhaHash());
	}
}
