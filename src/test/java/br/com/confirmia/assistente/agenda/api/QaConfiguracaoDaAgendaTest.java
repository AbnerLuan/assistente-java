package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;
import br.com.confirmia.assistente.ia.ClienteAnthropic;
import tools.jackson.databind.JsonNode;

/** QA da AG2: tenta quebrar as nove rotas de configurar a agenda (corpo malformado, limites, unicode, isolamento, permissões, concorrência, modelo fora do ar). Dados sintéticos; modelo mockado. */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.agenda.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta", "assistente.email.segundo-plano=false"})
class QaConfiguracaoDaAgendaTest extends TesteDaEquipe {

	private static final String B = "/api/cliente/agenda";
	private static final String HORARIO = "{\"seg\":[[\"08:00\",\"12:00\"]],\"ter\":[[\"08:00\",\"12:00\"]]}";
	private static final String USO_OK = "{\"usage\":{\"input_tokens\":5,\"output_tokens\":5},\"content\":[{\"type\":\"tool_use\",\"name\":\"sugerir_servicos\",\"input\":{\"nomes\":[\"Massagem\"]}}]}";
	private static final long RESPONSAVEL = 290;

	@MockitoBean(name = "clienteDaNuvem")
	ClienteAnthropic nuvem;
	@Autowired
	OperacoesDaAgenda operacoes;

	private String responsavel;
	private String soVer;
	private String recepcao;

	@BeforeEach
	void semear() throws Exception {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0));
		criarCliente(2, "Clinica Sintetica B", "ativo");
		numeroComBase(2, 201, "## Serviços e preços\nLimpeza de pele R$ 120\nDesign de sobrancelha R$ 50");
		responsavel = usuario(2, RESPONSAVEL, "resp.b", Map.of("cliente_config", "editar"));
		soVer = usuario(2, 291, "ver.b", Map.of("cliente_config", "ver"));
		recepcao = usuario(2, 292, "rec.b", Map.of("atendimento_conversas", "editar"));
		var r = pedirFora("PUT", "/api/equipe/clientes/2/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"qa da agenda\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	private static void numeroComBase(long cliente, long numero, String base) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (" + numero + ", 'atend-c" + cliente + "-" + numero
						+ "', 'Recepcao', '550000000" + numero
						+ "', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em, ia_base) VALUES (" + numero + ", 'ia_primeiro', '"
						+ HORARIO
						+ "', 'America/Sao_Paulo', now(), '" + base.replace("'", "''") + "')");
	}

	private String usuario(long cliente, long id, String login, Map<String, String> funcoes) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login
				+ "', 'x', false, now(), now())");
		funcoes.forEach((f, n) -> comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + f + "', '" + n + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	private MvcResult get(String token, String rota) {
		return pedirFora("GET", B + rota, token, null);
	}

	private MvcResult post(String token, String rota, String corpo) {
		return pedirFora("POST", B + rota, token, corpo);
	}

	private MvcResult put(String token, String rota, String corpo) {
		return pedirFora("PUT", B + rota, token, corpo);
	}

	private JsonNode configuracao() {
		var r = get(responsavel, "/configuracao");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private long recursoPadrao() {
		return configuracao().get("recursos").get(0).get("id").asLong();
	}

	private long contar(String tabela) {
		return Long.parseLong(comoSuperusuario("SELECT count(*) FROM " + tabela + " WHERE tenant_id = 2"));
	}

	private long servico(String nome, int duracao) {
		var r = post(responsavel, "/servicos", "{\"nome\":\"" + nome + "\",\"duracao_min\":" + duracao + "}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return corpo(r).get("id").asLong();
	}

	// --- corpo vazio, malformado e de tipo errado ---

	@Test
	void qa_ag2_corpo_malformado_ou_vazio_nunca_vira_500_e_nada_e_gravado() {
		configuracao();
		String[] corpos = {"", "{", "{\"nome\":", "[]", "null", "\"texto\"", "123", "true", "{\"nome\":\"X\",}", "\u0000",
				"{\"nome\":\"X\",\"duracao_min\":30}{\"x\":1}"};
		String[] rotas = {"/servicos", "/recursos", "/configuracao"};
		for (String rota : rotas) {
			for (String c : corpos) {
				var r = "/configuracao".equals(rota) ? put(responsavel, rota, c) : post(responsavel, rota, c);
				assertThat(status(r)).as(rota + " corpo=[" + c + "] -> " + texto(r)).isBetween(400, 499);
			}
		}
		for (String c : new String[]{"[]", "null", "{", ""}) {
			assertThat(status(put(responsavel, "/servicos/1", c))).as("PUT servicos/1 " + c).isBetween(400, 499);
			assertThat(status(put(responsavel, "/recursos/1", c))).as("PUT recursos/1 " + c).isBetween(400, 499);
		}
		assertThat(contar("agenda_servico")).isZero();
		assertThat(contar("agenda_recurso")).isEqualTo(1);
	}

	@Test
	void qa_ag2_objeto_vazio_no_post_de_servico_e_recurso_aponta_os_campos_obrigatorios() {
		configuracao();
		var s = post(responsavel, "/servicos", "{}");
		assertThat(status(s)).isEqualTo(422);
		assertThat(corpo(s).get("detail").size()).isEqualTo(2);
		var r = post(responsavel, "/recursos", "{}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").size()).isEqualTo(2);
	}

	@Test
	void qa_ag2_tipos_errados_dao_422_no_campo_e_nada_e_gravado() {
		configuracao();
		String[][] casos = {{"{\"nome\":\"X\",\"duracao_min\":\"30\"}", "duracao_min"}, {"{\"nome\":\"X\",\"duracao_min\":30.5}", "duracao_min"},
				{"{\"nome\":\"X\",\"duracao_min\":true}", "duracao_min"}, {"{\"nome\":\"X\",\"duracao_min\":null}", "duracao_min"},
				{"{\"nome\":\"X\",\"duracao_min\":[30]}", "duracao_min"},
				{"{\"nome\":123,\"duracao_min\":30}", "nome"}, {"{\"nome\":null,\"duracao_min\":30}", "nome"},
				{"{\"nome\":[\"a\"],\"duracao_min\":30}", "nome"},
				{"{\"nome\":\"X\",\"duracao_min\":30,\"ativo\":\"sim\"}", "ativo"},
				{"{\"nome\":\"X\",\"duracao_min\":30,\"ia_pode_marcar\":1}", "ia_pode_marcar"},
				{"{\"nome\":\"X\",\"duracao_min\":30,\"recurso_ids\":\"1\"}", "recurso_ids"},
				{"{\"nome\":\"X\",\"duracao_min\":30,\"recurso_ids\":[\"a\"]}", "recurso_ids"},
				{"{\"nome\":\"X\",\"duracao_min\":30,\"recurso_ids\":[null]}", "recurso_ids"},
				{"{\"nome\":\"X\",\"duracao_min\":30,\"recurso_ids\":[-1]}", "recurso_ids"},
				{"{\"nome\":\"X\",\"duracao_min\":30,\"nota_para_ia\":5}", "nota_para_ia"},
				{"{\"nome\":\"X\",\"duracao_min\":99999999999999999999}", "duracao_min"}};
		for (String[] caso : casos) {
			var r = post(responsavel, "/servicos", caso[0]);
			assertThat(status(r)).as(caso[0] + " " + texto(r)).isEqualTo(422);
			assertThat(corpo(r).get("detail").get(0).get("loc").get(1).asString()).as(caso[0]).isEqualTo(caso[1]);
		}
		assertThat(contar("agenda_servico")).isZero();
		for (String e : new String[]{"[]", "\"seg\"", "5", "null"}) {
			var r = put(responsavel, "/configuracao", "{\"expediente\":" + e + "}");
			assertThat(status(r)).as("expediente=" + e + " " + texto(r)).isEqualTo(422);
		}
		for (String c : new String[]{"{\"ofertas\":\"3\"}", "{\"ofertas\":null}", "{\"confirmacao_ativa\":\"true\"}", "{\"lista_de_espera\":0}", "{\"fuso\":5}",
				"{\"modo_ia\":null}"}) {
			assertThat(status(put(responsavel, "/configuracao", c))).as(c).isEqualTo(422);
		}
	}

	@Test
	void qa_ag2_campos_proibidos_na_configuracao_ativa_e_ligada_em_sao_422() {
		configuracao();
		assertThat(status(put(responsavel, "/configuracao", "{\"ativa\":true}"))).isEqualTo(422);
		assertThat(status(put(responsavel, "/configuracao", "{\"ligada_em\":\"2026-01-01T00:00:00Z\"}"))).isEqualTo(422);
		assertThat(status(put(responsavel, "/configuracao", "{\"id\":99}"))).isEqualTo(422);
		assertThat(configuracao().get("agenda").get("ativa").asBoolean()).isFalse();
		assertThat(configuracao().get("agenda").get("ligada_em").isNull()).isTrue();
	}

	@Test
	void qa_ag2_ids_do_caminho_invalidos_nao_viram_500() {
		configuracao();
		for (String id : new String[]{"abc", "0", "-1", "1.5", "99999999999999999999", "%20", "1%27%20OR%201=1"}) {
			assertThat(status(put(responsavel, "/servicos/" + id, "{}"))).as("servicos/" + id).isBetween(400, 422);
			assertThat(status(put(responsavel, "/recursos/" + id, "{}"))).as("recursos/" + id).isBetween(400, 422);
		}
	}

	// --- unicode e nomes enormes ---

	@Test
	void qa_ag2_unicode_vai_e_volta_sem_perda_e_o_limite_de_80_conta_caracteres_nao_bytes() {
		configuracao();
		var r = post(responsavel, "/servicos", "{\"nome\":\"Limpeza de pele ção ñ 日本語 é\",\"duracao_min\":30,\"nota_para_ia\":\"só após avaliação ✓\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("nome").asString()).isEqualTo("Limpeza de pele ção ñ 日本語 é");
		assertThat(configuracao().get("servicos").get(0).get("nota_para_ia").asString()).isEqualTo("só após avaliação ✓");
		assertThat(status(post(responsavel, "/servicos", "{\"nome\":\"" + "ç".repeat(80) + "\",\"duracao_min\":30}"))).isEqualTo(201);
		assertThat(status(post(responsavel, "/servicos", "{\"nome\":\"" + "ç".repeat(81) + "\",\"duracao_min\":30}"))).isEqualTo(422);
		// 80 emojis = 80 pontos de código (160 unidades UTF-16): cabem, como no CHECK do banco
		var emojis = post(responsavel, "/servicos", "{\"nome\":\"" + "😀".repeat(80) + "\",\"duracao_min\":30}");
		assertThat(status(emojis)).as("80 pontos de código: " + texto(emojis)).isEqualTo(201);
		assertThat(status(post(responsavel, "/servicos", "{\"nome\":\"" + "😀".repeat(81) + "\",\"duracao_min\":30}"))).isEqualTo(422);
	}

	@Test
	void qa_ag2_nome_enorme_so_espacos_e_controle_nao_derrubam() {
		configuracao();
		assertThat(status(post(responsavel, "/servicos", "{\"nome\":\"" + "x".repeat(200_000) + "\",\"duracao_min\":30}"))).isEqualTo(422);
		assertThat(status(post(responsavel, "/servicos", "{\"nome\":\"   \",\"duracao_min\":30}"))).isEqualTo(422);
		assertThat(status(post(responsavel, "/servicos", "{\"nome\":\"\\t\\n\",\"duracao_min\":30}"))).isEqualTo(422);
		assertThat(status(post(responsavel, "/servicos", "{\"nome\":\"A\\u0000B\",\"duracao_min\":30}"))).as("NUL no nome (o Postgres recusa o byte)")
				.isBetween(200, 499);
		assertThat(status(post(responsavel, "/recursos", "{\"tipo\":\"sala\",\"nome\":\"" + "y".repeat(200_000) + "\"}"))).isEqualTo(422);
		assertThat(status(post(responsavel, "/recursos", "{\"tipo\":\"sala\",\"nome\":\"" + "y".repeat(61) + "\"}"))).as("nome de recurso até 60")
				.isEqualTo(422);
		assertThat(status(put(responsavel, "/configuracao", "{\"texto_confirmacao\":\"" + "z".repeat(500_000) + "\"}"))).isBetween(400, 499);
	}

	@Test
	void qa_ag2_nome_com_aspas_html_e_sql_e_devolvido_literal() {
		var r = post(responsavel, "/servicos", "{\"nome\":\"<script>alert(1)</script> ' \\\" ; DROP TABLE agenda_servico;--\",\"duracao_min\":30}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(contar("agenda_servico")).isEqualTo(1);
		assertThat(corpo(r).get("nome").asString()).contains("<script>").contains("DROP TABLE").contains("\"");
	}

	// --- limites ---

	@Test
	void qa_ag2_duracao_zero_negativa_e_enorme_sao_422_e_5_e_480_sao_aceitos() {
		configuracao();
		for (String d : new String[]{"0", "-1", "-30", "4", "481", "2147483647", "2147483648", "-2147483648"}) {
			var r = post(responsavel, "/servicos", "{\"nome\":\"X\",\"duracao_min\":" + d + "}");
			assertThat(status(r)).as("duracao " + d + " " + texto(r)).isEqualTo(422);
		}
		assertThat(status(post(responsavel, "/servicos", "{\"nome\":\"Min\",\"duracao_min\":5}"))).isEqualTo(201);
		assertThat(status(post(responsavel, "/servicos", "{\"nome\":\"Max\",\"duracao_min\":480}"))).isEqualTo(201);
		long id = servico("Edit", 30);
		assertThat(status(put(responsavel, "/servicos/" + id, "{\"duracao_min\":0}"))).isEqualTo(422);
		assertThat(configuracao().get("servicos").get(2).get("duracao_min").asInt()).isEqualTo(30);
	}

	@Test
	void qa_ag2_pausa_e_intervalo_nos_limites() {
		configuracao();
		String base = "{\"nome\":\"X\",\"duracao_min\":60,";
		assertThat(status(post(responsavel, "/servicos", base + "\"pausa_inicio_min\":5,\"pausa_min\":5}"))).isEqualTo(201);
		assertThat(status(post(responsavel, "/servicos", base + "\"pausa_inicio_min\":25,\"pausa_min\":30}"))).as("termina 5 min antes do fim").isEqualTo(201);
		assertThat(status(post(responsavel, "/servicos", base + "\"pausa_inicio_min\":26,\"pausa_min\":30}"))).isEqualTo(422);
		assertThat(status(post(responsavel, "/servicos", base + "\"pausa_inicio_min\":-5,\"pausa_min\":10}"))).isEqualTo(422);
		assertThat(status(post(responsavel, "/servicos", base + "\"pausa_inicio_min\":10,\"pausa_min\":0}"))).isEqualTo(422);
		assertThat(status(post(responsavel, "/servicos", base + "\"pausa_inicio_min\":null,\"pausa_min\":10}"))).isEqualTo(422);
		assertThat(status(post(responsavel, "/servicos", base + "\"intervalo_depois_min\":-1}"))).isEqualTo(422);
		assertThat(status(post(responsavel, "/servicos", base + "\"intervalo_depois_min\":120}"))).isEqualTo(201);
		assertThat(status(post(responsavel, "/servicos", base + "\"intervalo_depois_min\":121}"))).isEqualTo(422);
		// encolher a duração de um serviço com pausa até a pausa não caber: 422, não 500
		long id = Long.parseLong(comoSuperusuario("SELECT id FROM agenda_servico WHERE tenant_id = 2 AND pausa_inicio_min = 5"));
		var r = put(responsavel, "/servicos/" + id, "{\"duracao_min\":10}");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
	}

	@Test
	void qa_ag2_expediente_invertido_sobreposto_vazio_e_malformado() {
		configuracao();
		String[] ruins = {"{\"seg\":[[\"08:00\",\"08:00\"]]}", "{\"seg\":[[\"18:00\",\"08:00\"]]}", "{\"seg\":[[\"08:00\",\"12:00\"],[\"11:59\",\"13:00\"]]}",
				"{\"seg\":[[\"12:00\",\"13:00\"],[\"08:00\",\"12:30\"]]}", "{\"seg\":[[\"8:00\",\"12:00\"]]}", "{\"seg\":[[\"08:00\",\"24:01\"]]}",
				"{\"seg\":[[\"08:60\",\"12:00\"]]}",
				"{\"seg\":[[\"08:00\"]]}", "{\"seg\":[[\"08:00\",\"09:00\",\"10:00\"]]}", "{\"seg\":\"08:00-12:00\"}", "{\"seg\":[[8,12]]}",
				"{\"seg\":[[null,null]]}",
				"{\"xyz\":[[\"08:00\",\"12:00\"]]}", "{\"seg\":null}"};
		for (String e : ruins) {
			var r = put(responsavel, "/configuracao", "{\"expediente\":" + e + "}");
			assertThat(status(r)).as(e + " -> " + texto(r)).isEqualTo(422);
			assertThat(corpo(r).get("detail").get(0).get("loc").get(1).asString()).isEqualTo("expediente");
		}
		assertThat(configuracao().get("agenda").get("expediente").get("seg").get(0).get(0).asString()).isEqualTo("08:00");
		assertThat(status(put(responsavel, "/configuracao", "{\"expediente\":{\"seg\":[[\"08:00\",\"12:00\"],[\"12:00\",\"18:00\"]]}}"))).as("faixas coladas")
				.isEqualTo(200);
		assertThat(status(put(responsavel, "/configuracao", "{\"expediente\":{}}"))).isEqualTo(200);
	}

	@Test
	void qa_ag2_expediente_do_recurso_invalido_e_422_e_nao_toca_o_recurso() {
		long id = recursoPadrao();
		for (String e : new String[]{"{\"ter\":[[\"17:00\",\"09:00\"]]}", "{\"ter\":[[\"09:00\",\"12:00\"],[\"10:00\",\"11:00\"]]}", "[]", "\"x\""}) {
			assertThat(status(put(responsavel, "/recursos/" + id, "{\"expediente\":" + e + "}"))).as(e).isEqualTo(422);
		}
		assertThat(configuracao().get("recursos").get(0).get("expediente").isNull()).isTrue();
	}

	@Test
	void qa_ag2_configuracao_da_agenda_com_valores_fora_de_faixa_e_4xx() {
		configuracao();
		String[] ruins = {"{\"fuso\":\"Marte/Base\"}", "{\"fuso\":\"\"}", "{\"modo_ia\":\"xpto\"}", "{\"ofertas\":0}", "{\"ofertas\":-1}", "{\"ofertas\":5}",
				"{\"antecedencia_min\":-1}",
				"{\"horizonte_dias\":0}", "{\"horizonte_dias\":-7}", "{\"horizonte_dias\":100000}", "{\"passo_min\":0}", "{\"passo_min\":-5}",
				"{\"confirmacao_hora\":\"25:00\"}",
				"{\"confirmacao_hora\":\"abc\"}", "{\"lembrete_min_antes\":-60}", "{\"distribuicao\":\"aleatoria\"}", "{\"max_futuros_por_contato\":-1}",
				"{\"antecedencia_min\":2147483648}"};
		for (String c : ruins) {
			var r = put(responsavel, "/configuracao", c);
			assertThat(status(r)).as(c + " -> " + texto(r)).isBetween(400, 499);
		}
		assertThat(configuracao().get("agenda").get("ofertas").asInt()).isEqualTo(3);
		assertThat(configuracao().get("agenda").get("fuso").asString()).isEqualTo("America/Sao_Paulo");
	}

	// --- ligar e desligar ---

	@Test
	void qa_ag2_ligar_so_com_servico_inativo_e_422_e_ligada_em_continua_nula() {
		configuracao();
		assertThat(status(post(responsavel, "/ligar", null))).isEqualTo(422);
		long s = servico("Corte", 30);
		assertThat(status(put(responsavel, "/servicos/" + s, "{\"ativo\":false}"))).isEqualTo(200);
		var r = post(responsavel, "/ligar", null);
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("Para ligar a agenda, cadastre pelo menos um serviço e um horário.");
		var c = configuracao().get("agenda");
		assertThat(c.get("ativa").asBoolean()).isFalse();
		assertThat(c.get("ligada_em").isNull()).isTrue();
	}

	@Test
	void qa_ag2_ligar_e_desligar_sao_idempotentes_e_desligar_sem_nunca_ter_ligado_nao_marca_ligada_em() {
		configuracao();
		var d = post(responsavel, "/desligar", null);
		assertThat(status(d)).as(texto(d)).isEqualTo(200);
		assertThat(corpo(d).get("ativa").asBoolean()).isFalse();
		assertThat(corpo(d).get("ligada_em").isNull()).as("desligar sem nunca ter ligado").isTrue();
		servico("Corte", 30);
		var a = corpo(post(responsavel, "/ligar", null)).get("ligada_em").asString();
		relogio.avancar(java.time.Duration.ofHours(3));
		responsavel = tokenDoUsuario(RESPONSAVEL);
		var b = post(responsavel, "/ligar", null);
		assertThat(status(b)).isEqualTo(200);
		assertThat(corpo(b).get("ligada_em").asString()).isEqualTo(a);
		post(responsavel, "/desligar", null);
		assertThat(status(post(responsavel, "/desligar", null))).isEqualTo(200);
	}

	// --- último profissional ---

	@Test
	void qa_ag2_sala_ativa_nao_conta_como_profissional_para_desativar_o_unico() {
		long carla = recursoPadrao();
		post(responsavel, "/recursos", "{\"tipo\":\"sala\",\"nome\":\"Sala 1\"}");
		var r = put(responsavel, "/recursos/" + carla, "{\"ativo\":false}");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
	}

	@Test
	void qa_ag2_desativar_o_ultimo_profissional_com_compromissos_futuros_recusa_e_nao_mexe_neles() throws Exception {
		long carla = recursoPadrao();
		long limpeza = servico("Limpeza", 60);
		var inicio = LocalDateTime.of(2026, 10, 20, 10, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant();
		long agendaId = Long.parseLong(comoSuperusuario("SELECT id FROM agenda WHERE tenant_id = 2"));
		var marcado = br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(() -> ContextoDoCliente.executar(new IdDoCliente(2),
				() -> operacoes.marcar(new PedidoDeMarcacao(agendaId,
						limpeza, null, inicio, null, null, new PedidoDeMarcacao.Contato(null, "Ana Teste", "5500000000101"), Origem.PAINEL, false, false, "",
						null, new Autor(Origem.PAINEL, RESPONSAVEL)))));
		var antes = comoSuperusuario("SELECT situacao || '|' || inicio FROM agenda_compromisso WHERE id = " + marcado.id());
		var r = put(responsavel, "/recursos/" + carla, "{\"ativo\":false,\"nome\":\"Carla\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").get(0).get("msg").asString()).isEqualTo("A agenda precisa de pelo menos uma pessoa que atende.");
		assertThat(comoSuperusuario("SELECT situacao || '|' || inicio FROM agenda_compromisso WHERE id = " + marcado.id())).isEqualTo(antes);
		assertThat(comoSuperusuario("SELECT nome FROM agenda_recurso WHERE id = " + carla)).as("nada muda, nem o nome do mesmo PUT").isNotEqualTo("Carla");
		assertThat(configuracao().get("recursos").get(0).get("ativo").asBoolean()).isTrue();
	}

	@Test
	void qa_ag2_com_dois_profissionais_so_o_ultimo_a_sair_e_recusado_e_reativar_reabre() {
		long carla = recursoPadrao();
		long bia = corpo(post(responsavel, "/recursos", "{\"tipo\":\"profissional\",\"nome\":\"Bia\"}")).get("id").asLong();
		assertThat(status(put(responsavel, "/recursos/" + carla, "{\"ativo\":false}"))).isEqualTo(200);
		assertThat(status(put(responsavel, "/recursos/" + bia, "{\"ativo\":false}"))).isEqualTo(422);
		assertThat(status(put(responsavel, "/recursos/" + carla, "{\"ativo\":true}"))).isEqualTo(200);
		assertThat(status(put(responsavel, "/recursos/" + bia, "{\"ativo\":false}"))).isEqualTo(200);
		assertThat(status(put(responsavel, "/recursos/" + carla, "{\"ativo\":false}"))).isEqualTo(422);
		assertThat(status(put(responsavel, "/recursos/" + bia, "{\"ativo\":false}"))).as("desativar quem já está desativado").isEqualTo(200);
	}

	// --- permissões ---

	@Test
	void qa_ag2_sem_token_token_lixo_e_papel_sem_cliente_config_recebem_401_ou_403_em_todas_as_rotas() {
		String[][] rotas = {{"GET", "/configuracao", null}, {"PUT", "/configuracao", "{}"}, {"POST", "/recursos", "{\"tipo\":\"sala\",\"nome\":\"S\"}"},
				{"PUT", "/recursos/1", "{}"},
				{"POST", "/servicos", "{\"nome\":\"X\",\"duracao_min\":30}"}, {"PUT", "/servicos/1", "{}"}, {"POST", "/servicos/sugestao", null},
				{"POST", "/ligar", null},
				{"POST", "/desligar", null}};
		for (String[] rota : rotas) {
			assertThat(status(pedirFora(rota[0], B + rota[1], null, rota[2]))).as("sem token " + rota[0] + rota[1]).isEqualTo(401);
			assertThat(status(pedirFora(rota[0], B + rota[1], "lixo.lixo.lixo", rota[2]))).as("token lixo " + rota[0] + rota[1]).isEqualTo(401);
			assertThat(status(pedirFora(rota[0], B + rota[1], recepcao, rota[2]))).as("recepcao " + rota[0] + rota[1]).isEqualTo(403);
			if (!"GET".equals(rota[0])) {
				assertThat(status(pedirFora(rota[0], B + rota[1], soVer, rota[2]))).as("so ver " + rota[0] + rota[1]).isEqualTo(403);
			}
		}
		assertThat(contar("agenda_servico")).isZero();
	}

	@Test
	void qa_ag2_usuario_sem_nenhuma_permissao_e_o_token_da_equipe_nao_acessam_as_rotas_do_cliente() {
		String nada = usuario(2, 293, "nada.b", Map.of());
		assertThat(status(get(nada, "/configuracao"))).isEqualTo(403);
		assertThat(status(get(tokenDoDonoDaEquipe(), "/configuracao"))).as("token da equipe não é de cliente").isBetween(401, 404);
	}

	// --- isolamento ---

	@Test
	void qa_ag2_cliente_c_nao_ve_nem_altera_a_configuracao_do_b_e_a_sugestao_le_so_a_propria_base() throws Exception {
		servico("Do B", 30);
		criarCliente(3, "Clinica Sintetica C", "ativo");
		numeroComBase(3, 301, "");
		String c = usuario(3, 390, "resp.c", Map.of("cliente_config", "editar"));
		var lig = pedirFora("PUT", "/api/equipe/clientes/3/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"qa da agenda cliente c\"}");
		assertThat(status(lig)).isEqualTo(200);
		var deC = corpo(get(c, "/configuracao"));
		assertThat(deC.get("servicos").size()).isZero();
		assertThat(deC.get("recursos").size()).isEqualTo(1);
		long recursoDeB = recursoPadrao();
		assertThat(deC.get("recursos").get(0).get("id").asLong()).isNotEqualTo(recursoDeB);
		var po = put(c, "/configuracao", "{\"ofertas\":1}");
		assertThat(status(po)).as(texto(po)).isEqualTo(200);
		assertThat(configuracao().get("agenda").get("ofertas").asInt()).isEqualTo(3);
		assertThat(status(post(c, "/ligar", null))).isEqualTo(422);
		var s = post(c, "/servicos/sugestao", null);
		assertThat(status(s)).as(texto(s)).isEqualTo(200);
		assertThat(corpo(s).get("motivo").asString()).isEqualTo("sem_servicos_na_base");
		org.mockito.Mockito.verifyNoInteractions(nuvem);
		long servicoDeB = configuracao().get("servicos").get(0).get("id").asLong();
		assertThat(status(put(c, "/servicos/" + servicoDeB, "{\"ativo\":false}"))).isEqualTo(404);
		assertThat(status(put(c, "/recursos/" + recursoDeB, "{\"ativo\":false}"))).isEqualTo(404);
		assertThat(status(post(c, "/servicos", "{\"nome\":\"X\",\"duracao_min\":30,\"recurso_ids\":[" + recursoDeB + "]}"))).isEqualTo(422);
		assertThat(comoSuperusuario("SELECT ativo FROM agenda_servico WHERE id = " + servicoDeB)).isEqualTo("t");
		assertThat(comoSuperusuario("SELECT ativo FROM agenda_recurso WHERE id = " + recursoDeB)).isEqualTo("t");
	}

	// --- concorrência ---

	private <T> List<T> emParalelo(int n, java.util.function.IntFunction<Callable<T>> tarefa) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(n);
		try {
			var largada = new CountDownLatch(1);
			var futuros = new ArrayList<Future<T>>();
			for (int i = 0; i < n; i++) {
				Callable<T> t = tarefa.apply(i);
				futuros.add(pool.submit(() -> {
					largada.await();
					return t.call();
				}));
			}
			largada.countDown();
			var saida = new ArrayList<T>();
			for (var f : futuros) {
				saida.add(f.get(60, java.util.concurrent.TimeUnit.SECONDS));
			}
			return saida;
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void qa_ag2_cag2_7_get_da_configuracao_em_10_threads_cria_uma_agenda_so() throws Exception {
		comoSuperusuarioExecutar("DELETE FROM agenda WHERE tenant_id = 2");
		var respostas = emParalelo(10, i -> () -> {
			var r = get(responsavel, "/configuracao");
			return status(r) + "|" + (status(r) == 200 ? corpo(r).get("recursos").size() : texto(r));
		});
		assertThat(respostas).as("todas as respostas").containsOnly("200|1");
		assertThat(contar("agenda")).isEqualTo(1);
		assertThat(contar("agenda_recurso")).isEqualTo(1);
	}

	@Test
	void qa_ag2_get_em_10_threads_com_agenda_ja_existente_nao_duplica_nada() throws Exception {
		configuracao();
		var respostas = emParalelo(10, i -> () -> status(get(responsavel, "/configuracao")));
		assertThat(respostas).containsOnly(200);
		assertThat(contar("agenda")).isEqualTo(1);
		assertThat(contar("agenda_recurso")).isEqualTo(1);
	}

	@Test
	void qa_ag2_criar_servico_com_o_mesmo_nome_em_paralelo_nunca_da_500() throws Exception {
		configuracao();
		var respostas = emParalelo(8, i -> () -> status(post(responsavel, "/servicos", "{\"nome\":\"Corte\",\"duracao_min\":30}")));
		assertThat(respostas).as("nenhum 5xx").allMatch(s -> s < 500);
		long criados = respostas.stream().filter(s -> s == 201).count();
		assertThat(contar("agenda_servico")).as("o que respondeu 201 está no banco").isEqualTo(criados);
		assertThat(criados).isGreaterThanOrEqualTo(1);
	}

	@Test
	void qa_ag2_criar_recurso_em_paralelo_nao_da_500() throws Exception {
		configuracao();
		var respostas = emParalelo(6, i -> () -> status(post(responsavel, "/recursos", "{\"tipo\":\"profissional\",\"nome\":\"P" + i + "\"}")));
		assertThat(respostas).containsOnly(201);
		assertThat(contar("agenda_recurso")).isEqualTo(7);
	}

	@Test
	void qa_ag2_dois_profissionais_desativados_ao_mesmo_tempo_nunca_deixam_a_agenda_sem_ninguem() throws Exception {
		for (int rodada = 0; rodada < 5; rodada++) {
			comoSuperusuarioExecutar("UPDATE agenda_recurso SET ativo = true WHERE tenant_id = 2");
			var c = configuracao();
			long carla = c.get("recursos").get(0).get("id").asLong();
			long bia = c.get("recursos").size() < 2 ? corpo(post(responsavel, "/recursos", "{\"tipo\":\"profissional\",\"nome\":\"Bia\"}")).get("id").asLong()
					: c.get("recursos").get(1).get("id").asLong();
			long[] ids = {carla, bia};
			var respostas = emParalelo(2, i -> () -> status(put(responsavel, "/recursos/" + ids[i], "{\"ativo\":false}")));
			assertThat(respostas).as("rodada " + rodada).allMatch(s -> s == 200 || s == 422);
			assertThat(comoSuperusuario("SELECT count(*) FROM agenda_recurso WHERE tenant_id = 2 AND tipo = 'profissional' AND ativo"))
					.as("rodada " + rodada + " " + respostas)
					.isNotEqualTo("0");
		}
	}

	@Test
	void qa_ag2_ligar_em_paralelo_grava_uma_so_ligada_em() throws Exception {
		configuracao();
		servico("Corte", 30);
		var respostas = emParalelo(6, i -> () -> corpo(post(responsavel, "/ligar", null)).get("ligada_em").asString());
		assertThat(respostas.stream().distinct().count()).isEqualTo(1);
	}

	// --- sugestão com o modelo fora do ar ---

	private void modeloRetorna(String json) throws Exception {
		when(nuvem.criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class)))
				.thenReturn(tools.jackson.databind.json.JsonMapper.builder().build().readTree(json));
	}

	@Test
	void qa_ag2_sugestao_com_o_modelo_em_erro_timeout_ou_resposta_invalida_responde_503_ou_vazio_sem_gravar_servico() throws Exception {
		configuracao();
		when(nuvem.criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class))).thenThrow(new RuntimeException("500 do provedor com segredo-falso-123"));
		var r = post(responsavel, "/servicos/sugestao", null);
		assertThat(status(r)).as(texto(r)).isEqualTo(503);
		assertThat(texto(r)).doesNotContain("segredo-falso-123").doesNotContain("Limpeza de pele");
		when(nuvem.criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class))).thenThrow(new java.net.http.HttpTimeoutException("prazo"));
		assertThat(status(post(responsavel, "/servicos/sugestao", null))).isEqualTo(503);
		for (String invalida : new String[]{"{}", "{\"content\":[]}", "{\"content\":[{\"type\":\"text\",\"text\":\"não sei\"}]}", "{\"content\":null}",
				"{\"content\":[{\"type\":\"tool_use\",\"name\":\"sugerir_servicos\",\"input\":{}}]}",
				"{\"content\":[{\"type\":\"tool_use\",\"name\":\"sugerir_servicos\",\"input\":{\"nomes\":\"a\"}}]}",
				"{\"content\":[{\"type\":\"tool_use\",\"name\":\"sugerir_servicos\",\"input\":{\"nomes\":[1,null,{\"a\":1}]}}]}"}) {
			modeloRetorna(invalida);
			comoSuperusuarioExecutar("DELETE FROM uso WHERE tenant_id = 2 AND tipo = 'agenda_sugestao'");
			var x = post(responsavel, "/servicos/sugestao", null);
			assertThat(status(x)).as(invalida + " -> " + texto(x)).isIn(200, 503);
			if (status(x) == 200) {
				assertThat(corpo(x).get("nomes").size()).as(invalida).isZero();
			}
		}
		assertThat(contar("agenda_servico")).isZero();
	}

	@Test
	void qa_ag2_sugestao_limpa_a_saida_maximo_20_sem_duplicata_sem_vazio_e_limita_o_tamanho() throws Exception {
		configuracao();
		var nomes = new StringBuilder();
		for (int i = 0; i < 30; i++) {
			nomes.append("\"Servico ").append(i).append("\",");
		}
		nomes.append("\"  Servico 1  \",\"SERVIÇO 2\",\"\",\"   \",\"").append("n".repeat(200)).append("\"");
		modeloRetorna(
				"{\"usage\":{\"input_tokens\":5,\"output_tokens\":5},\"content\":[{\"type\":\"tool_use\",\"name\":\"sugerir_servicos\",\"input\":{\"nomes\":["
						+ nomes + "]}}]}");
		var r = post(responsavel, "/servicos/sugestao", null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var lista = corpo(r).get("nomes");
		assertThat(lista.size()).isLessThanOrEqualTo(20);
		var vistos = new java.util.HashSet<String>();
		for (JsonNode n : lista) {
			String t = n.asString();
			assertThat(t).isNotBlank().hasSizeLessThanOrEqualTo(80).isEqualTo(t.strip());
			assertThat(vistos.add(t.toLowerCase())).as("duplicata " + t).isTrue();
		}
		assertThat(contar("agenda_servico")).isZero();
	}

	@Test
	void qa_ag2_sugestao_sem_usage_na_resposta_nao_quebra() throws Exception {
		configuracao();
		modeloRetorna("{\"content\":[{\"type\":\"tool_use\",\"name\":\"sugerir_servicos\",\"input\":{\"nomes\":[\"Massagem\"]}}]}");
		var r = post(responsavel, "/servicos/sugestao", null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("nomes").toString()).isEqualTo("[\"Massagem\"]");
	}

	@Test
	void qa_ag2_sugestao_em_paralelo_respeita_o_limite_de_5_por_hora() throws Exception {
		configuracao();
		modeloRetorna(USO_OK);
		var respostas = emParalelo(10, i -> () -> status(post(responsavel, "/servicos/sugestao", null)));
		assertThat(respostas.stream().filter(s -> s == 200).count()).as(respostas.toString()).isEqualTo(5);
		assertThat(respostas.stream().filter(s -> s == 429).count()).as(respostas.toString()).isEqualTo(5);
		org.mockito.Mockito.verify(nuvem, org.mockito.Mockito.times(5)).criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class));
	}

	@Test
	void qa_ag2_o_limite_da_sugestao_volta_depois_de_uma_hora() throws Exception {
		configuracao();
		modeloRetorna(USO_OK);
		for (int i = 0; i < 5; i++) {
			assertThat(status(post(responsavel, "/servicos/sugestao", null))).isEqualTo(200);
		}
		assertThat(status(post(responsavel, "/servicos/sugestao", null))).isEqualTo(429);
		relogio.avancar(java.time.Duration.ofMinutes(61));
		responsavel = tokenDoUsuario(RESPONSAVEL);
		assertThat(status(post(responsavel, "/servicos/sugestao", null))).isEqualTo(200);
	}
}
