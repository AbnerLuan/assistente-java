package br.com.confirmia.assistente.base.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * A linha de comando de recuperação (spec F4, F4a, D8, CAF4.13): conecta como o dono do schema, lê a senha só da entrada padrão, sobe a versão da sessão e nunca
 * imprime, loga nem grava a senha.
 */
@ExtendWith(OutputCaptureExtension.class)
class EquipeCliTest {

	private static final String NOVA = "Senha-Nova-Do-Dono-2026";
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

	private Map<String, String> ambiente() {
		return Map.of("ASSISTENTE_DB_URL", base.banco.url(), "ASSISTENTE_DB_DONO_USUARIO", PostgresDeTeste.DONO, "ASSISTENTE_DB_DONO_SENHA",
				base.banco.senhaDoDono());
	}

	private int rodar(String entrada, String... args) {
		return EquipeCli.executar(args, ambiente(), new ByteArrayInputStream(entrada.getBytes(StandardCharsets.UTF_8)),
				new PrintStream(saida, true, StandardCharsets.UTF_8),
				new PrintStream(erro, true, StandardCharsets.UTF_8));
	}

	private String saida() {
		return saida.toString(StandardCharsets.UTF_8);
	}

	private String erro() {
		return erro.toString(StandardCharsets.UTF_8);
	}

	@Test
	void caf4_13_redefinir_senha_muda_o_hash_sobe_a_versao_e_nao_mostra_a_senha(CapturedOutput log) {
		var antes = base.repositorio.dono().orElseThrow();
		assertThat(rodar(NOVA + "\n", "redefinir-senha", "dono")).isZero();
		var depois = base.repositorio.dono().orElseThrow();
		assertThat(depois.senhaHash()).isNotEqualTo(antes.senhaHash());
		assertThat(SenhaScrypt.confere(NOVA, depois.senhaHash())).isTrue();
		assertThat(SenhaScrypt.confere("senha-antiga-do-dono", depois.senhaHash())).isFalse();
		assertThat(depois.versaoSessao()).isEqualTo(antes.versaoSessao() + 1);
		assertThat(saida().strip()).isEqualTo("senha redefinida para dono");
		assertThat(erro()).isEmpty();
		assertThat(saida() + erro() + log.getAll()).doesNotContain(NOVA).doesNotContain(depois.senhaHash());
	}

	@Test
	void caf4_13_o_login_e_normalizado_e_o_fim_de_linha_do_windows_sai() {
		assertThat(rodar(NOVA + "\r\n", "redefinir-senha", "  DONO ")).isZero();
		assertThat(SenhaScrypt.confere(NOVA, base.repositorio.dono().orElseThrow().senhaHash())).isTrue();
	}

	@Test
	void caf4_13_reativar_liga_o_membro_e_derruba_as_sessoes() {
		base.comoSuperusuario("UPDATE equipe.membro SET ativo = false");
		var antes = base.repositorio.dono().orElseThrow();
		assertThat(rodar("", "reativar", "dono")).isZero();
		var depois = base.repositorio.dono().orElseThrow();
		assertThat(depois.ativo()).isTrue();
		assertThat(depois.versaoSessao()).isEqualTo(antes.versaoSessao() + 1);
		assertThat(depois.senhaHash()).isEqualTo(antes.senhaHash());
		assertThat(saida().strip()).isEqualTo("membro dono reativado");
	}

	@Test
	void caf4_13_criar_membro_cria_equipe_com_troca_pendente() {
		assertThat(rodar("Provisoria-Boa-2026\n", "criar-membro", "bia", "--nome", "Bia da Equipe")).isZero();
		var bia = base.repositorio.porLogin("bia").orElseThrow();
		assertThat(bia.papel().valor()).isEqualTo("equipe");
		assertThat(bia.trocarSenha()).isTrue();
		assertThat(bia.nome()).isEqualTo("Bia da Equipe");
		assertThat(SenhaScrypt.confere("Provisoria-Boa-2026", bia.senhaHash())).isTrue();
		assertThat(saida()).doesNotContain("Provisoria-Boa-2026");
	}

	@Test
	void caf4_13_criar_membro_com_login_de_usuario_do_painel_ou_de_outro_membro_e_recusado() {
		base.comoSuperusuario(
				"INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em, tenant_id) VALUES ('carlos', 'C', 'x', now(), now(), 1)");
		assertThat(rodar("Provisoria-Boa-2026\n", "criar-membro", "carlos")).isEqualTo(1);
		assertThat(erro()).contains("já existe");
		assertThat(rodar("Provisoria-Boa-2026\n", "criar-membro", "dono")).isEqualTo(1);
		assertThat(base.texto("SELECT count(*) FROM equipe.membro")).isEqualTo("1");
	}

	@Test
	void login_que_nao_existe_e_recusado_sem_mudar_nada() {
		assertThat(rodar(NOVA + "\n", "redefinir-senha", "ninguem")).isEqualTo(1);
		assertThat(rodar("", "reativar", "ninguem")).isEqualTo(1);
		assertThat(erro()).contains("Não existe membro");
	}

	static java.util.stream.Stream<String> senhasInvalidas() {
		return java.util.stream.Stream.of("", "curta", "dono", "x".repeat(129));
	}

	@ParameterizedTest
	@org.junit.jupiter.params.provider.MethodSource("senhasInvalidas")
	void senha_que_nao_serve_ou_ausente_e_recusada_antes_de_tocar_no_banco(String senha, CapturedOutput log) {
		var antes = base.repositorio.dono().orElseThrow();
		assertThat(rodar(senha.isEmpty() ? "" : senha + "\n", "redefinir-senha", "dono")).isEqualTo(2);
		assertThat(base.repositorio.dono().orElseThrow()).isEqualTo(antes);
		assertThat(saida() + erro() + log.getAll()).as("a senha nunca é repetida").doesNotContain(senha.isEmpty() ? "\u0000" : senha + "\n");
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "redefinir-senha", "apagar dono", "redefinir-senha dono senha-por-argumento", "reativar dono extra", "criar-membro bia --nome",
			"criar-membro bia --senha x"})
	void uso_incorreto_da_2_e_a_senha_nunca_e_argumento(String linha) {
		String[] args = linha.isEmpty() ? new String[0] : linha.split(" ");
		assertThat(rodar(NOVA + "\n", args)).isEqualTo(2);
		assertThat(base.repositorio.dono().orElseThrow().versaoSessao()).isEqualTo(1);
	}

	@Test
	void login_invalido_da_2() {
		assertThat(rodar(NOVA + "\n", "redefinir-senha", "ab")).isEqualTo(2);
		assertThat(rodar(NOVA + "\n", "redefinir-senha", "com espaco")).isEqualTo(2);
	}

	@Test
	void sem_o_ambiente_do_banco_da_2_e_com_senha_errada_do_dono_do_schema_falha_sem_vazar() {
		int semAmbiente = EquipeCli.executar(new String[]{"reativar", "dono"}, Map.of(), new ByteArrayInputStream(new byte[0]), new PrintStream(saida, true),
				new PrintStream(erro, true));
		assertThat(semAmbiente).isEqualTo(2);
		var errado = Map.of("ASSISTENTE_DB_URL", base.banco.url(), "ASSISTENTE_DB_DONO_USUARIO", PostgresDeTeste.DONO, "ASSISTENTE_DB_DONO_SENHA",
				"senha-errada-do-banco");
		int comSenhaErrada = EquipeCli.executar(new String[]{"reativar", "dono"}, errado, new ByteArrayInputStream(new byte[0]), new PrintStream(saida, true),
				new PrintStream(erro, true));
		assertThat(comSenhaErrada).isEqualTo(1);
		assertThat(erro()).doesNotContain("senha-errada-do-banco");
	}

	@Test
	void a_aplicacao_nao_consegue_o_que_a_cli_faz_sem_a_camada_o_cliente_nao_redefine() {
		// a CLI só funciona porque abre a camada; a mesma conexão sem ela não altera nada
		var antes = base.repositorio.dono().orElseThrow();
		base.comoSuperusuario("SELECT 1");
		try (var c = base.banco.comoDonoSemCliente().getConnection(); var s = c.createStatement()) {
			assertThat(s.executeUpdate("UPDATE equipe.membro SET nome = 'x'")).isZero();
		}
		catch (java.sql.SQLException falha) {
			throw new IllegalStateException(falha);
		}
		assertThat(base.repositorio.dono().orElseThrow()).isEqualTo(antes);
	}
}
