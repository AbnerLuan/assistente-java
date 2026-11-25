package br.com.confirmia.assistente.base.banco.migracao;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** Spec F1a, Escopo 4: a linha de comando do migrador (a que roda a partir da imagem), com a saída e a senha injetadas. */
class MigradorCliTest {

	private static final class Saida {
		final ByteArrayOutputStream saida = new ByteArrayOutputStream();
		final ByteArrayOutputStream erro = new ByteArrayOutputStream();
		int codigo;

		Saida rodar(String senha, String... args) {
			codigo = MigradorCli.executar(args, senha, new PrintStream(saida, true, StandardCharsets.UTF_8),
					new PrintStream(erro, true, StandardCharsets.UTF_8));
			return this;
		}

		String texto() {
			return saida.toString(StandardCharsets.UTF_8) + erro.toString(StandardCharsets.UTF_8);
		}
	}

	@Test
	void migra_aplicando_o_schema_e_imprime_a_conferencia_sem_conteudo_nem_senha() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.vazio();
			var cli = new Saida().rodar(banco.senhaDoDono(), "--sqlite", origem.arquivo().toString(), "--url", banco.url(), "--usuario", PostgresDeTeste.DONO,
					"--fuso", "America/Sao_Paulo", "--aplicar-schema", "--usuario-app", PostgresDeTeste.APP);

			assertThat(cli.codigo).as(cli.texto()).isZero();
			String texto = cli.texto();
			assertThat(texto).contains("Schema: 3 migração(ões) do Flyway aplicada(s)").contains("Migrado e conferido: 30 tabelas").contains("mensagem ")
					.contains("hash_origem=").contains("OK").doesNotContain("DIVERGE");
			assertThat(texto).doesNotContain(banco.senhaDoDono()).doesNotContain("日本語").doesNotContain("hash-sintetico").doesNotContain("chave_normal");
		}
	}

	@Test
	void sem_o_schema_aplicado_recusa_e_diz_para_rodar_o_flyway() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			var banco = PostgresDeTeste.vazio();
			var cli = new Saida().rodar(banco.senhaDoDono(), "--sqlite", origem.arquivo().toString(), "--url", banco.url(), "--usuario", PostgresDeTeste.DONO,
					"--fuso", "UTC");
			assertThat(cli.codigo).isEqualTo(1);
			assertThat(cli.texto()).contains("Migração recusada").contains("Flyway");
		}
	}

	@Test
	void valor_fora_do_tipo_sai_com_1_e_a_mensagem_nao_tem_o_conteudo() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("UPDATE servico SET headers_json = '{\"a\": " + SqliteSintetico.CONTEUDO_SECRETO + "'");
			var banco = PostgresDeTeste.migradoNaV3();
			var cli = new Saida().rodar(banco.senhaDoDono(), "--sqlite", origem.arquivo().toString(), "--url", banco.url(), "--usuario", PostgresDeTeste.DONO,
					"--fuso", "UTC");
			assertThat(cli.codigo).isEqualTo(1);
			assertThat(cli.texto()).contains("tabela servico").contains("coluna headers_json").doesNotContain(SqliteSintetico.CONTEUDO_SECRETO);
		}
	}

	@Test
	void senha_errada_sai_com_1_sem_citar_a_senha_nem_a_mensagem_do_driver() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			var banco = PostgresDeTeste.migradoNaV3();
			var cli = new Saida().rodar("senha-errada-sintetica", "--sqlite", origem.arquivo().toString(), "--url", banco.url(), "--usuario",
					PostgresDeTeste.DONO, "--fuso", "UTC");
			assertThat(cli.codigo).isEqualTo(1);
			assertThat(cli.texto()).doesNotContain("senha-errada-sintetica");
		}
	}

	@Test
	void uso_incorreto_sai_com_2() {
		assertThat(new Saida().rodar("s", "--sqlite", "a.db").codigo).isEqualTo(2);
		assertThat(new Saida().rodar(null, "--sqlite", "a.db", "--url", "u", "--usuario", "x", "--fuso", "UTC").codigo).isEqualTo(2);
		assertThat(new Saida().rodar("s", "--sqlite", "a.db", "--url", "u", "--usuario", "x", "--fuso", "Marte/Olimpo").codigo).isEqualTo(2);
		assertThat(new Saida().rodar("s", "--sqlite", "a.db", "--url", "u", "--usuario", "x", "--fuso", "UTC", "--aplicar-schema").codigo).isEqualTo(2);
		var desconhecido = new Saida().rodar("s", "--senha", "segredo-na-linha");
		assertThat(desconhecido.codigo).isEqualTo(2);
		assertThat(desconhecido.texto()).doesNotContain("segredo-na-linha");
		var posicional = new Saida().rodar("s", "segredo-na-linha");
		assertThat(posicional.codigo).isEqualTo(2);
		assertThat(posicional.texto()).doesNotContain("segredo-na-linha");
	}
}
