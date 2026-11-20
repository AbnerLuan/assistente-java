package br.com.confirmia.assistente.sessao;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import br.com.confirmia.assistente.AssistenteApplication;
import br.com.confirmia.assistente.nucleo.Monotonico;
import br.com.confirmia.assistente.nucleo.RelogioDeTeste;

/**
 * Sobe a aplicação inteira (um contexto Spring) com um perfil, um JWT_SECRET e um SQLite em arquivo próprios, para os
 * testes de "dois perfis no mesmo processo" (D15), de reinício e de subida com configuração inválida (CA09.10). Tudo no
 * loopback ({@code server.address=127.0.0.1}, porta 0), sem Evolution nem Anthropic reais. O tempo vem de um
 * {@link RelogioDeTeste} único, compartilhado pelos contextos (a "hora" dos dois lados é a mesma).
 *
 * <p>
 * PAINEL_MASTER_SECRET e PAINEL_OUTRO_URL entram pela "variável de ambiente" do contexto (o caminho de produção do
 * {@code Segredos}), sempre as duas, mesmo vazias: um valor herdado da máquina nunca liga o recurso.
 */
final class PaineisDeTeste {

	static final RelogioDeTeste RELOGIO = new RelogioDeTeste();
	private static final AtomicInteger SEQ = new AtomicInteger();

	private PaineisDeTeste() {
	}

	/**
	 * O mesmo relógio nos dois lados. Sem @Configuration de propósito: com o estereótipo, o component scan do
	 * {@code @SpringBootTest} a pegaria e poluiria todos os outros contextos de teste (dois Clock @Primary).
	 */
	static class RelogioUnico {

		@Bean
		@Primary
		RelogioDeTeste relogioDeTesteDosPaineis() {
			return RELOGIO;
		}

		@Bean
		@Primary
		Monotonico monotonicoDeTesteDosPaineis() {
			return RELOGIO.monotonico();
		}
	}

	record Painel(ConfigurableApplicationContext ctx, MockMvc mvc, JdbcClient jdbc, Path arquivo, String perfil,
			String jwtSecret) implements AutoCloseable {

		@Override
		public void close() {
			ctx.close();
		}
	}

	static Path novoBanco() {
		try {
			Path arquivo = Files.createTempDirectory("passe-painel-" + SEQ.incrementAndGet()).resolve("teste.db");
			try (var conexao = DriverManager.getConnection("jdbc:sqlite:" + url(arquivo))) {
				var dados = new org.springframework.jdbc.datasource.SingleConnectionDataSource(conexao, true);
				new ResourceDatabasePopulator(new ClassPathResource("banco/schema-python.sql")).execute(dados);
			}
			return arquivo;
		}
		catch (IOException | java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static String url(Path arquivo) {
		return arquivo.toString().replace('\\', '/');
	}

	/** Sobe o contexto; lança o que a subida lançar. */
	static ConfigurableApplicationContext subir(String perfil, String jwtSecret, Path banco, String master, String url) {
		var args = new ArrayList<String>();
		args.add("--spring.datasource.url=jdbc:sqlite:" + url(banco));
		args.add("--spring.profiles.active=test");
		args.add("--server.port=0");
		args.add("--server.address=127.0.0.1");
		args.add("--spring.main.banner-mode=off");
		args.add("--assistente.perfil=" + perfil);
		args.add("--assistente.jwt-secret=" + jwtSecret);
		if (perfil.equals("ATENDIMENTO")) {
			args.add("--assistente.evolution-instance=atend-teste");
		}
		var ambiente = new HashMap<String, String>();
		ambiente.put("PAINEL_MASTER_SECRET", master);
		ambiente.put("PAINEL_OUTRO_URL", url);
		var env = new StandardEnvironment() {
			@Override
			public Map<String, Object> getSystemEnvironment() {
				var mapa = new HashMap<>(super.getSystemEnvironment());
				mapa.putAll(ambiente);
				return mapa;
			}
		};
		return new SpringApplicationBuilder(AssistenteApplication.class).sources(RelogioUnico.class)
			.web(WebApplicationType.SERVLET)
			.environment(env)
			.run(args.toArray(String[]::new));
	}

	static Painel painel(String perfil, String jwtSecret, Path banco, String master, String url) {
		var ctx = subir(perfil, jwtSecret, banco, master, url);
		return new Painel(ctx, MockMvcBuilders.webAppContextSetup((WebApplicationContext) ctx).build(),
				ctx.getBean(JdbcClient.class), banco, perfil, jwtSecret);
	}

	/** Todas as tabelas e linhas do arquivo, em texto: para provar "banco intacto" e procurar segredo. */
	static String despejo(Path banco) {
		var partes = new ArrayList<String>();
		try (var conexao = DriverManager.getConnection("jdbc:sqlite:" + url(banco))) {
			var tabelas = new ArrayList<String>();
			try (var rs = conexao.createStatement()
				.executeQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name")) {
				while (rs.next()) {
					tabelas.add(rs.getString(1));
				}
			}
			for (String t : tabelas) {
				partes.add("## " + t);
				try (var rs = conexao.createStatement().executeQuery("SELECT * FROM \"" + t + "\"")) {
					int n = rs.getMetaData().getColumnCount();
					while (rs.next()) {
						var linha = new ArrayList<String>();
						for (int i = 1; i <= n; i++) {
							linha.add(String.valueOf(rs.getObject(i)));
						}
						partes.add(String.join("|", linha));
					}
				}
			}
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
		return String.join("\n", partes);
	}

	static List<String> mensagensDaCausa(Throwable t) {
		var lista = new ArrayList<String>();
		for (Throwable c = t; c != null; c = c.getCause()) {
			lista.add(c.getClass().getName() + ": " + c.getMessage());
		}
		return lista;
	}

	static byte[] bytes(String s) {
		return s.getBytes(StandardCharsets.UTF_8);
	}

	static UncheckedIOException io(IOException e) {
		return new UncheckedIOException(e);
	}
}
