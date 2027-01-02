package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CA01.8: sem rede e sem banco real; o banco de cada teste nasce do schema do Flyway (PostgreSQL do Testcontainers, esvaziado por TRUNCATE). */
class BancoDeTesteTest extends TesteBase {

	private static final String SNAPSHOT = "SELECT table_name || '.' || column_name || ':' || data_type || ':' || is_nullable AS c FROM information_schema.columns "
			+ "WHERE table_schema = 'public' ORDER BY table_name, ordinal_position";

	@Autowired
	private Environment ambiente;

	@Test
	void ca01_8_o_banco_dos_testes_e_o_postgresql_do_container_e_nunca_o_real() {
		String url = ambiente.getProperty("spring.datasource.url");
		assertThat(url).startsWith("jdbc:postgresql://").doesNotContain("sqlite");
		assertThat(ambiente.getProperty("spring.datasource.username")).isEqualTo("assistente_app");
	}

	@Test
	void ca01_8_todas_as_tabelas_do_schema_existem_e_so_elas() throws Exception {
		String ddl = Files.readString(Path.of("src/main/resources/db/migration/V1__schema.sql"));
		var m = Pattern.compile("CREATE TABLE (\\w+) \\(").matcher(ddl);
		var esperadas = new java.util.TreeSet<String>();
		while (m.find()) {
			esperadas.add(m.group(1));
		}
		// V4 (spec F2a): cliente (a aplicação só o lê); parceiro nem aparece no information_schema para ela (sem nenhum privilégio)
		esperadas.add("cliente");
		// V8 (spec F3b): os limites por cliente (a aplicação lê o limite e lê e insere o aviso)
		esperadas.add("limite_do_cliente");
		esperadas.add("aviso_de_limite");
		// V13 (VR, retomada)
		esperadas.addAll(java.util.List.of("retomada_config", "retomada_envio", "contato_sem_retomada"));
		// V14 (spec C, C1): o aceite do cliente
		esperadas.add("aceite");
		// V16 (VP, próximo passo)
		esperadas.add("proximo_passo");
		// V20 (P2): o painel do cliente (primeiros passos, nome e logo)
		esperadas.add("painel_do_cliente");
		// V21 (R1): o relatório emitido
		esperadas.add("relatorio_emitido");
		// V26 (R3): o valor médio da conta em reais
		esperadas.add("relatorio_config");
		// V17 (C2): a identidade do usuário (e-mail verificado)
		esperadas.add("identidade_do_usuario");
		// V22 (C3): o formulário de ativação
		esperadas.add("formulario_de_ativacao");
		// V27 (J): a reserva do aviso jurídico e o registro de acesso
		esperadas.addAll(java.util.List.of("aviso_juridico", "registro_de_acesso"));
		// V35 (G3): os contatos que a IA não responde
		esperadas.add("contato_ignorado");
		// V37 (M): a memória do contato e do número
		esperadas.addAll(java.util.List.of("memoria_numero", "memoria_contato", "memoria_fato"));
		// V43 (U5, U17): a leitura da conversa por pessoa (não lida)
		esperadas.add("conversa_leitura");
		// V44 (AG1): a agenda
		esperadas.addAll(java.util.List.of("agenda", "agenda_numero", "agenda_recurso", "agenda_servico", "agenda_servico_recurso", "agenda_compromisso",
				"agenda_ocupacao",
				"agenda_bloqueio", "agenda_evento", "agenda_espera", "agenda_envio"));
		// V48 (AG5): a vez do número e o aviso do dia
		esperadas.addAll(java.util.List.of("agenda_envio_numero", "agenda_aviso_do_dia"));
		// V49 (AG6): as vagas que abrem horário
		esperadas.add("agenda_vaga");
		// V50 (AG7): os comandos do grupo e os telefones de aviso do dono
		esperadas.addAll(java.util.List.of("agenda_comando", "agenda_aviso_telefone", "agenda_recado", "agenda_recado_item"));
		// V51 (X, lote 2): as etapas da ativação feitas pela equipe
		esperadas.add("ativacao_etapa");
		// V58 (spec Meta, Lote 1): credenciais, templates, status e custo do canal oficial
		esperadas.addAll(java.util.List.of("numero_meta", "meta_template_estado", "meta_status_mensagem", "meta_custo_diario"));
		var existentes = jdbc.sql("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' "
				+ "AND table_name <> 'flyway_schema_history'").query(String.class).list();
		assertThat(existentes).containsExactlyInAnyOrderElementsOf(esperadas);
		assertThat(existentes).contains("log_servidor", "painel_usuario", "painel_permissao", "painel_auditoria");
	}

	@Test
	void ca01_8_cada_teste_comeca_com_o_banco_vazio_a_partir_do_schema_1() {
		semear(momento(0), "INFO", "o", "deixa lixo");
		jdbc.sql("INSERT INTO painel_auditoria (login, metodo, rota, status, criado_em) VALUES ('x','GET','/y',200,'2026-10-12T10:00:00')")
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
		var antes = jdbc.sql(SNAPSHOT).query(String.class).list();
		pegarComoDono("nivel", "ERROR", "busca", "x");
		chamar(pedido("/api/logs/origens", tokenDoDono()));
		var depois = jdbc.sql(SNAPSHOT).query(String.class).list();
		assertThat(depois).isEqualTo(antes);
	}
}
