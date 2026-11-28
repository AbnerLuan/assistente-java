package br.com.confirmia.assistente.base.teste;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.postgresql.PostgreSQLContainer;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.conversas.RepositorioDeLembretes;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * QA da F1c: o template de teste afrouxa o cast int4 -> boolean (pg_cast.castcontext = 'a'), o que o servidor de produção não tem. Aqui sobe
 * um PostgreSQL PRÓPRIO, sem esse cast, com o schema do Flyway e a aplicação como APP, e exercita pelas rotas e repositórios de produção
 * tudo que grava boolean (agentes, serviços, números, conversas, lembretes, usuários). Se algum caminho de produção ainda passa int para
 * coluna boolean, falha aqui com 500 / exceção (o stack aponta o arquivo). Semeadura feita com boolean de verdade, como o dono do schema.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(ConfigDeTeste.class)
@ExtendWith(ClienteDoTeste.class)
class SemCastDeBooleanQaTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final PostgreSQLContainer PG = new PostgreSQLContainer("postgres:16-alpine");
	private static String url;

	static {
		PG.start();
		try (Connection c = PG.createConnection(""); Statement s = c.createStatement()) {
			s.execute("CREATE ROLE " + PostgresDeTeste.DONO + " LOGIN PASSWORD 'senha-sintetica-dono'");
			s.execute("CREATE ROLE " + PostgresDeTeste.APP + " LOGIN PASSWORD 'senha-sintetica-app'");
			// F2b: o papel dono das funções de resolução do cliente (V6) e a entrada do dono nele, como o postgres-assistente.sh faz
			s.execute("CREATE ROLE " + SchemaDoPostgres.PAPEL_RESOLVEDOR + " NOLOGIN BYPASSRLS");
			s.execute("GRANT " + SchemaDoPostgres.PAPEL_RESOLVEDOR + " TO " + PostgresDeTeste.DONO);
			s.execute("CREATE DATABASE semcast OWNER " + PostgresDeTeste.DONO);
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
		String base = PG.getJdbcUrl();
		int barra = base.indexOf('/', "jdbc:postgresql://".length());
		int consulta = base.indexOf('?', barra);
		url = base.substring(0, barra + 1) + "semcast" + (consulta < 0 ? "" : base.substring(consulta));
		try {
			var superu = new org.postgresql.ds.PGSimpleDataSource();
			superu.setUrl(url);
			superu.setUser(PG.getUsername());
			superu.setPassword(PG.getPassword());
			try (Connection c = superu.getConnection(); Statement s = c.createStatement()) {
				s.execute("CREATE EXTENSION IF NOT EXISTS unaccent");
			}
			var dono = new org.postgresql.ds.PGSimpleDataSource();
			dono.setUrl(url);
			dono.setUser(PostgresDeTeste.DONO);
			dono.setPassword("senha-sintetica-dono");
			SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP);
			// a subida não cria mais o dono (spec X): o dono entra como o banco de produção o tem (id 1, versão 1)
			PostgresDeTeste.semearODono(new PostgresDeTeste.Banco(url));
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	@DynamicPropertySource
	static void banco(DynamicPropertyRegistry registro) {
		registro.add("spring.datasource.url", () -> url);
		registro.add("assistente.evolution-url", () -> EvolutionFalsa.compartilhada().url());
	}

	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcClient jdbc;
	@Autowired
	RelogioDeTeste relogio;
	@Autowired
	RepositorioDeLembretes lembretes;

	private String token() {
		String payload = "{\"sub\":\"e:1\",\"v\":1,\"exp\":" + relogio.instant().plus(Duration.ofHours(1)).getEpochSecond() + "}";
		return TesteBase.assinar(TesteBase.CABECALHO, payload, TesteBase.SEGREDO);
	}

	private MvcResult chamar(String metodo, String url, String corpo) throws Exception {
		var b = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(metodo), url).header("Authorization", "Bearer " + token());
		if (corpo != null) {
			b.contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8));
		}
		return mvc.perform(b).andReturn();
	}

	private static String texto(MvcResult r) {
		return new String(r.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	private JsonNode ok(String metodo, String url, String corpo, int esperado) throws Exception {
		var r = chamar(metodo, url, corpo);
		assertThat(r.getResponse().getStatus()).as(metodo + " " + url + " -> " + texto(r)).isEqualTo(esperado);
		var t = texto(r);
		return t.isBlank() ? null : JSON.readTree(t);
	}

	/** O número principal (semeado uma vez, com boolean de verdade). */
	private long principal() {
		jdbc.sql("INSERT INTO numero (instancia, apelido, principal, ativo, status, criado_em) VALUES ('princ', 'P', TRUE, TRUE, 'conectado', "
				+ "'2026-10-01T00:00:00') ON CONFLICT DO NOTHING").update();
		return jdbc.sql("SELECT id FROM numero WHERE principal").query(Long.class).single();
	}

	@Test
	void sonda_o_banco_do_experimento_nao_tem_o_cast_afrouxado() {
		// Sem isto o experimento não prova nada: int em coluna boolean tem de ser recusado aqui
		assertThatThrownBy(() -> jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ferramentas_json, ativo, criado_em, atualizado_em) "
				+ "VALUES ('x', 'p', 'm', '[]', ?, '2026-10-01T00:00:00', '2026-10-01T00:00:00')").param(1).update()).rootCause()
				.hasMessageContaining("is of type boolean but expression is of type integer");
	}

	@Test
	void sem_cast_agentes_criar_ativar_desativar_duplicar_excluir() throws Exception {
		var criado = ok("POST", "/api/agentes", "{\"nome\": \"A1\", \"system_prompt\": \"p\", \"ativo\": false}", 201);
		long id = criado.get("id").asLong();
		ok("PUT", "/api/agentes/" + id, "{\"nome\": \"A1\", \"system_prompt\": \"p\", \"ativo\": true}", 200);
		ok("PUT", "/api/agentes/" + id, "{\"nome\": \"A1\", \"system_prompt\": \"p\", \"ativo\": false}", 200);
		ok("POST", "/api/agentes/" + id + "/duplicar", null, 201);
		ok("GET", "/api/agentes", null, 200);
		ok("DELETE", "/api/agentes/" + id, null, 204);
	}

	@Test
	void sem_cast_servicos_criar_atualizar_permite_rede_interna() throws Exception {
		var criado = ok("POST", "/api/servicos",
				"{\"nome\": \"S1\", \"webhook_url\": \"https://servico.example.com/h\", \"ativo\": true, \"permite_rede_interna\": true}", 201);
		long id = criado.get("id").asLong();
		ok("PUT", "/api/servicos/" + id, "{\"nome\": \"S1\", \"webhook_url\": \"https://servico.example.com/h\", \"ativo\": false}", 200);
		ok("PUT", "/api/servicos/" + id,
				"{\"nome\": \"S1\", \"webhook_url\": \"https://servico.example.com/h\", \"ativo\": true, \"permite_rede_interna\": false}", 200);
		ok("DELETE", "/api/servicos/" + id, null, 204);
	}

	@Test
	void sem_cast_numeros_cadastrar_ativar_desativar_e_principal_lido() throws Exception {
		EvolutionFalsa.compartilhada().zerar();
		var criado = ok("POST", "/api/numeros", "{\"instancia\": \"semcast\", \"apelido\": \"B\"}", 201);
		long id = criado.get("id").asLong();
		ok("PATCH", "/api/numeros/" + id, "{\"ativo\": false}", 200);
		ok("PATCH", "/api/numeros/" + id, "{\"ativo\": true}", 200);
		// principal: semeado como o dono, boolean de verdade; só leituras de produção (WHERE principal)
		principal();
		ok("GET", "/api/numeros", null, 200);
		ok("GET", "/api/status", null, 200);
	}

	@Test
	void sem_cast_conversas_cadastrar_autorizar_responder_sempre_e_lembretes() throws Exception {
		long numero = principal();
		long agente = ok("POST", "/api/agentes", "{\"nome\": \"AC\", \"system_prompt\": \"p\"}", 201).get("id").asLong();
		var conversa = ok("POST", "/api/conversas", "{\"jid\": \"5511900000077@s.whatsapp.net\", \"numero_id\": " + numero
				+ ", \"destino_tipo\": \"AGENTE\", \"destino_id\": " + agente + ", \"autorizada\": false, \"responder_sempre\": true}", 201);
		long id = conversa.get("id").asLong();
		ok("PUT", "/api/conversas/" + id, "{\"autorizada\": true}", 200);
		ok("PUT", "/api/conversas/" + id, "{\"autorizada\": false, \"responder_sempre\": false}", 200);
		ok("PUT", "/api/conversas/" + id, "{\"responder_sempre\": true, \"apelido\": \"Zé\"}", 200);
		// repete o cadastro (caminho do UPDATE do upsert)
		ok("POST", "/api/conversas", "{\"jid\": \"5511900000077@s.whatsapp.net\", \"numero_id\": " + numero + ", \"destino_tipo\": \"AGENTE\", \"destino_id\": "
				+ agente + ", \"autorizada\": true}", 200);
		ok("GET", "/api/conversas?autorizada=true", null, 200);
		ok("GET", "/api/conversas?autorizada=false", null, 200);
		// lembretes: criar, listar pendentes, cancelar
		long lembrete = lembretes.criarLembrete(id, "beber agua", "2026-10-13T10:00:00");
		assertThat(lembretes.lembretesPendentes(id)).hasSize(1);
		assertThat(lembretes.cancelarLembrete(id, lembrete)).isTrue();
		assertThat(lembretes.cancelarLembrete(id, lembrete)).isFalse();
		assertThat(lembretes.lembretesPendentes(id)).isEmpty();
	}

	@Test
	void sem_cast_usuarios_criar_ativar_desativar_e_trocar_senha() throws Exception {
		var criado = ok("POST", "/api/usuarios", "{\"login\": \"fulano\", \"nome\": \"Fulano\", \"permissoes\": {\"agentes\": \"ver\"}, \"ativo\": true}", 201);
		long id = criado.get("id").asLong();
		ok("PUT", "/api/usuarios/" + id, "{\"ativo\": false}", 200);
		ok("PUT", "/api/usuarios/" + id, "{\"ativo\": true}", 200);
		ok("POST", "/api/usuarios/" + id + "/senha", null, 200);
		ok("GET", "/api/usuarios", null, 200);
	}
}
