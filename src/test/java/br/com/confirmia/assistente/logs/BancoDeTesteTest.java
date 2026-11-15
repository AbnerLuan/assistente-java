package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.nucleo.TesteBase;

/** CA01.8: sem rede e sem banco real; o banco de cada teste nasce do schema do Python. */
class BancoDeTesteTest extends TesteBase {

	@Autowired
	private Environment ambiente;

	@Test
	void ca01_8_o_banco_dos_testes_e_sqlite_em_memoria_e_nunca_um_arquivo() {
		String url = ambiente.getProperty("spring.datasource.url");
		assertThat(url).startsWith("jdbc:sqlite:file:").contains("mode=memory");
		assertThat(url).doesNotContain("MEMORIA_DB").doesNotContain(".db");
	}

	@Test
	void ca01_8_todas_as_tabelas_do_schema_do_python_existem_e_so_elas() throws Exception {
		String ddl = Files.readString(Path.of("src/test/resources/banco/schema-python.sql"));
		var m = Pattern.compile("CREATE TABLE \"?(\\w+)\"? \\(").matcher(ddl);
		var esperadas = new java.util.TreeSet<String>();
		while (m.find()) {
			esperadas.add(m.group(1));
		}
		var existentes = jdbc.sql("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'")
			.query(String.class).list();
		assertThat(existentes).containsExactlyInAnyOrderElementsOf(esperadas);
		assertThat(existentes).contains("log_servidor", "painel_usuario", "painel_permissao", "painel_auditoria");
	}

	@Test
	void ca01_8_cada_teste_comeca_com_o_banco_vazio_a_partir_do_schema_1() {
		semear(momento(0), "INFO", "o", "deixa lixo");
		jdbc.sql("INSERT INTO painel_auditoria (login, metodo, rota, status, criado_em) VALUES ('x','GET','/y',200,'z')")
			.update();
		assertThat(jdbc.sql("SELECT count(*) FROM log_servidor").query(Long.class).single()).isEqualTo(1L);
	}

	@Test
	void ca01_8_cada_teste_comeca_com_o_banco_vazio_a_partir_do_schema_2() {
		for (String tabela : List.of("log_servidor", "painel_auditoria", "painel_usuario", "painel_permissao")) {
			assertThat(jdbc.sql("SELECT count(*) FROM " + tabela).query(Long.class).single()).as(tabela).isZero();
		}
	}

	@Test
	void ca01_8_o_java_nao_cria_nem_altera_tabela() {
		var antes = jdbc.sql("SELECT sql FROM sqlite_master ORDER BY name").query(String.class).list();
		pegarComoDono("nivel", "ERROR", "busca", "x");
		chamar(pedido("/api/logs/origens", tokenDoDono()));
		var depois = jdbc.sql("SELECT sql FROM sqlite_master ORDER BY name").query(String.class).list();
		assertThat(depois).isEqualTo(antes);
	}
}
