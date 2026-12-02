package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Map;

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

/**
 * As nove rotas de configurar a agenda (spec AG2) por HTTP, no cliente 2 com a chave geral ligada e a função {@code agenda} ligada pela equipe: permissões e menu (CAG2.3), o portão (CAG2.4),
 * o assistente "Só eu" e "mais de um profissional" (CAG2.1, CAG2.7, CAG2.8), as validações (CAG2.2), ligar e desligar (CAG2.10), compromissos futuros (CAG2.11), o último profissional (CAG2.12),
 * o isolamento (CAG2.13) e a sugestão que nunca grava (CAG2.6, CAG2.14). Modelo mockado; dados sintéticos.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.agenda.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta", "assistente.email.segundo-plano=false"})
class RotasDaConfiguracaoDaAgendaTest extends TesteDaEquipe {

	private static final String B = "/api/cliente/agenda";
	private static final String HORARIO = "{\"seg\":[[\"08:00\",\"12:00\"]],\"ter\":[[\"08:00\",\"12:00\"]],\"qua\":[[\"08:00\",\"12:00\"]],\"qui\":[[\"08:00\",\"12:00\"]],\"sex\":[[\"08:00\",\"12:00\"]]}";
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
		ligarAFuncao(2);
	}

	private void ligarAFuncao(long cliente) {
		var r = pedirFora("PUT", "/api/equipe/clientes/" + cliente + "/acessos/agenda", tokenDoDonoDaEquipe(),
				"{\"ligada\":true,\"motivo\":\"teste da agenda\"}");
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

	// --- CAG2.3 ---

	@Test
	void cag2_3_responsavel_configura_quem_so_ve_le_e_recebe_403_ao_gravar_e_a_recepcao_recebe_403_em_tudo() {
		assertThat(status(get(responsavel, "/configuracao"))).isEqualTo(200);
		assertThat(status(get(soVer, "/configuracao"))).isEqualTo(200);
		assertThat(status(put(soVer, "/configuracao", "{}"))).isEqualTo(403);
		assertThat(status(post(soVer, "/servicos", "{\"nome\":\"X\",\"duracao_min\":30}"))).isEqualTo(403);
		assertThat(status(post(soVer, "/ligar", null))).isEqualTo(403);
		assertThat(status(get(recepcao, "/configuracao"))).isEqualTo(403);
		assertThat(status(post(recepcao, "/servicos/sugestao", null))).isEqualTo(403);
		var menuDoResponsavel = corpo(obterFora("/api/cliente/painel", responsavel)).get("menu").toString();
		assertThat(menuDoResponsavel).contains("agenda-configurar");
		assertThat(corpo(obterFora("/api/cliente/painel", soVer)).get("menu").toString()).doesNotContain("agenda-configurar");
		assertThat(corpo(obterFora("/api/cliente/painel", recepcao)).get("menu").toString()).doesNotContain("agenda-configurar");
	}

	// --- CAG2.4 ---

	@Test
	void cag2_4_com_a_funcao_desligada_para_o_cliente_todas_as_rotas_respondem_404_e_o_menu_e_o_de_hoje() {
		criarCliente(3, "Clinica Sintetica C", "ativo");
		String c = usuario(3, 390, "resp.c", Map.of("cliente_config", "editar"));
		String[][] rotas = {{"GET", "/configuracao", null}, {"PUT", "/configuracao", "{}"}, {"POST", "/recursos", "{\"tipo\":\"sala\",\"nome\":\"S\"}"},
				{"PUT", "/recursos/1", "{}"},
				{"POST", "/servicos", "{\"nome\":\"X\",\"duracao_min\":30}"}, {"PUT", "/servicos/1", "{}"}, {"POST", "/servicos/sugestao", null},
				{"POST", "/ligar", null},
				{"POST", "/desligar", null}};
		for (String[] rota : rotas) {
			var r = pedirFora(rota[0], B + rota[1], c, rota[2]);
			assertThat(status(r)).as(rota[0] + " " + rota[1]).isEqualTo(404);
			assertThat(texto(r)).contains("Not Found");
		}
		assertThat(corpo(obterFora("/api/cliente/painel", c)).get("menu").toString()).doesNotContain("agenda-configurar");
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda WHERE tenant_id = 3")).isEqualTo("0");
	}

	// --- CAG2.7 e CAG2.1 ---

	@Test
	void cag2_7_o_primeiro_get_cria_a_agenda_padrao_uma_so_e_abre_o_assistente() {
		// ligar a função já cria a agenda (gancho da AG1); aqui ela some, como no cliente que teve a função ligada com a chave geral desligada
		comoSuperusuarioExecutar("DELETE FROM agenda WHERE tenant_id = 2");
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda WHERE tenant_id = 2")).isEqualTo("0");
		var c = configuracao();
		assertThat(c.get("agenda").get("ligada_em").isNull()).isTrue();
		assertThat(c.get("agenda").get("ativa").asBoolean()).isFalse();
		assertThat(c.get("agenda").get("expediente").get("seg").get(0).get(0).asString()).isEqualTo("08:00");
		assertThat(c.get("agenda").get("expediente").propertyNames()).containsExactly("seg", "ter", "qua", "qui", "sex", "sab", "dom");
		assertThat(c.get("agenda").get("expediente").get("sab").size()).isZero();
		assertThat(c.get("recursos").size()).isEqualTo(1);
		assertThat(c.get("recursos").get(0).get("tipo").asString()).isEqualTo("profissional");
		assertThat(c.get("servicos").size()).isZero();
		configuracao();
		assertThat(contar("agenda")).isEqualTo(1);
		assertThat(contar("agenda_recurso")).isEqualTo(1);
	}

	@Test
	void cag2_1_so_eu_dois_servicos_e_ligar_grava_a_agenda_ativa_com_os_padroes() {
		long recurso = recursoPadrao();
		servico("Limpeza de pele", 60);
		servico("Design de sobrancelha", 30);
		var r = post(responsavel, "/ligar", null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("ativa").asBoolean()).isTrue();
		assertThat(corpo(r).get("ligada_em").asString()).contains("-03:00");
		var c = configuracao();
		assertThat(c.get("servicos").size()).isEqualTo(2);
		assertThat(c.get("recursos").size()).isEqualTo(1);
		assertThat(c.get("recursos").get(0).get("id").asLong()).isEqualTo(recurso);
		assertThat(c.get("agenda").get("modo_ia").asString()).isEqualTo("marca");
		assertThat(c.get("agenda").get("antecedencia_min").asInt()).isEqualTo(120);
		assertThat(c.get("agenda").get("horizonte_dias").asInt()).isEqualTo(30);
		assertThat(c.get("agenda").get("ofertas").asInt()).isEqualTo(3);
		assertThat(comoSuperusuario("SELECT count(*) FROM agenda_servico WHERE tenant_id = 2 AND ativo")).isEqualTo("2");
	}

	// --- CAG2.8 ---

	@Test
	void cag2_8_mais_de_um_profissional_renomeia_o_padrao_cria_o_segundo_e_o_expediente_proprio_vai_e_volta() {
		long carla = recursoPadrao();
		var renomeado = put(responsavel, "/recursos/" + carla, "{\"nome\":\"Carla\"}");
		assertThat(status(renomeado)).as(texto(renomeado)).isEqualTo(200);
		assertThat(corpo(renomeado).get("id").asLong()).isEqualTo(carla);
		var bia = post(responsavel, "/recursos", "{\"tipo\":\"profissional\",\"nome\":\"Bia\",\"ordem\":1}");
		assertThat(status(bia)).as(texto(bia)).isEqualTo(201);
		long biaId = corpo(bia).get("id").asLong();
		assertThat(corpo(bia).get("ordem").asInt()).isEqualTo(1);
		var proprio = put(responsavel, "/recursos/" + biaId, "{\"expediente\":{\"ter\":[[\"09:00\",\"17:00\"]],\"qui\":[[\"09:00\",\"17:00\"]]}}");
		assertThat(status(proprio)).as(texto(proprio)).isEqualTo(200);
		assertThat(corpo(proprio).get("expediente").get("ter").get(0).get(0).asString()).isEqualTo("09:00");
		assertThat(corpo(proprio).get("expediente").get("seg").size()).isZero();
		assertThat(corpo(proprio).get("nome").asString()).isEqualTo("Bia");
		var mesmo = put(responsavel, "/recursos/" + biaId, "{\"expediente\":null}");
		assertThat(corpo(mesmo).get("expediente").isNull()).isTrue();
		var sala = post(responsavel, "/recursos", "{\"tipo\":\"sala\",\"nome\":\"Sala 1\"}");
		assertThat(corpo(sala).get("tipo").asString()).isEqualTo("sala");
		var tirou = put(responsavel, "/recursos/" + biaId, "{\"ativo\":false}");
		assertThat(status(tirou)).isEqualTo(200);
		assertThat(corpo(tirou).get("ativo").asBoolean()).isFalse();
		assertThat(status(put(responsavel, "/recursos/" + biaId, "{\"tipo\":\"sala\"}"))).isEqualTo(422);
	}

	// --- CAG2.9 ---

	@Test
	void cag2_9_o_mais_opcoes_do_servico_grava_e_rele_todos_os_campos() {
		long sala = corpo(post(responsavel, "/recursos", "{\"tipo\":\"sala\",\"nome\":\"Sala 1\"}")).get("id").asLong();
		long carla = recursoPadrao();
		var r = post(responsavel, "/servicos",
				"{\"nome\":\"Peeling\",\"duracao_min\":90,\"pausa_inicio_min\":30,\"pausa_min\":30,\"intervalo_depois_min\":15,\"ia_pode_marcar\":false,"
						+ "\"nota_para_ia\":\"só depois de avaliação\",\"recurso_ids\":[" + carla + "," + sala + "]}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var lido = configuracao().get("servicos").get(0);
		assertThat(lido.get("pausa_inicio_min").asInt()).isEqualTo(30);
		assertThat(lido.get("pausa_min").asInt()).isEqualTo(30);
		assertThat(lido.get("intervalo_depois_min").asInt()).isEqualTo(15);
		assertThat(lido.get("ia_pode_marcar").asBoolean()).isFalse();
		assertThat(lido.get("nota_para_ia").asString()).isEqualTo("só depois de avaliação");
		assertThat(lido.get("recurso_ids").size()).isEqualTo(2);
		// PUT com corpo completo e parcial
		long id = lido.get("id").asLong();
		var p = put(responsavel, "/servicos/" + id, "{\"pausa_inicio_min\":null,\"pausa_min\":null,\"recurso_ids\":[]}");
		assertThat(status(p)).as(texto(p)).isEqualTo(200);
		assertThat(corpo(p).get("pausa_min").isNull()).isTrue();
		assertThat(corpo(p).get("recurso_ids").size()).isZero();
		assertThat(corpo(p).get("nome").asString()).isEqualTo("Peeling");
	}

	// --- CAG2.2 ---

	@Test
	void cag2_2_cada_regra_recusa_com_422_no_campo_certo_e_nada_e_gravado() {
		configuracao();
		String[][] casos = {{"{\"nome\":\"X\",\"duracao_min\":3}", "duracao_min"}, {"{\"nome\":\"X\",\"duracao_min\":481}", "duracao_min"},
				{"{\"nome\":\"\",\"duracao_min\":30}", "nome"}, {"{\"nome\":\"" + "n".repeat(81) + "\",\"duracao_min\":30}", "nome"},
				{"{\"nome\":\"X\",\"duracao_min\":60,\"pausa_inicio_min\":10}", "pausa_min"},
				{"{\"nome\":\"X\",\"duracao_min\":60,\"pausa_inicio_min\":30,\"pausa_min\":30}", "pausa_min"},
				{"{\"nome\":\"X\",\"duracao_min\":60,\"pausa_inicio_min\":2,\"pausa_min\":10}", "pausa_inicio_min"},
				{"{\"nome\":\"X\",\"duracao_min\":60,\"nota_para_ia\":\"" + "n".repeat(201) + "\"}", "nota_para_ia"},
				{"{\"nome\":\"X\",\"duracao_min\":60,\"intervalo_depois_min\":121}", "intervalo_depois_min"},
				{"{\"nome\":\"X\",\"duracao_min\":60,\"recurso_ids\":[987654]}", "recurso_ids"}, {"{\"nome\":\"X\"}", "duracao_min"},
				{"{\"nome\":\"X\",\"duracao_min\":60,\"inventado\":1}", "inventado"}};
		for (String[] caso : casos) {
			var r = post(responsavel, "/servicos", caso[0]);
			assertThat(status(r)).as(caso[0] + " " + texto(r)).isEqualTo(422);
			var loc = corpo(r).get("detail").get(0).get("loc");
			assertThat(loc.get(0).asString()).isEqualTo("body");
			assertThat(loc.get(1).asString()).as(caso[0]).isEqualTo(caso[1]);
			assertThat(corpo(r).get("detail").get(0).get("msg").asString()).isNotBlank();
		}
		assertThat(contar("agenda_servico")).isZero();
		var invertida = put(responsavel, "/configuracao", "{\"expediente\":{\"seg\":[[\"18:00\",\"08:00\"]]}}");
		assertThat(status(invertida)).isEqualTo(422);
		assertThat(corpo(invertida).get("detail").get(0).get("loc").get(1).asString()).isEqualTo("expediente");
		var sobreposta = put(responsavel, "/configuracao", "{\"expediente\":{\"seg\":[[\"08:00\",\"12:00\"],[\"11:00\",\"13:00\"]]}}");
		assertThat(status(sobreposta)).isEqualTo(422);
		assertThat(status(put(responsavel, "/configuracao", "{\"ofertas\":9}"))).isEqualTo(422);
		assertThat(configuracao().get("agenda").get("expediente").get("seg").get(0).get(0).asString()).isEqualTo("08:00");
	}

	// --- CAG2.10 ---

	@Test
	void cag2_10_ligar_sem_servico_ou_sem_expediente_recusa_ligar_grava_uma_vez_e_desligar_mantem_tudo() {
		configuracao();
		var sem = post(responsavel, "/ligar", null);
		assertThat(status(sem)).isEqualTo(422);
		assertThat(corpo(sem).get("detail").asString()).isEqualTo("Para ligar a agenda, cadastre pelo menos um serviço e um horário.");
		servico("Corte", 30);
		assertThat(status(put(responsavel, "/configuracao", "{\"expediente\":{}}"))).isEqualTo(200);
		assertThat(status(post(responsavel, "/ligar", null))).as("sem faixa no expediente").isEqualTo(422);
		assertThat(status(put(responsavel, "/configuracao", "{\"expediente\":{\"seg\":[[\"08:00\",\"12:00\"]]}}"))).isEqualTo(200);
		var ligada = post(responsavel, "/ligar", null);
		assertThat(status(ligada)).as(texto(ligada)).isEqualTo(200);
		String primeira = corpo(ligada).get("ligada_em").asString();
		relogio.avancar(java.time.Duration.ofMinutes(10));
		var desligada = post(responsavel, "/desligar", null);
		assertThat(corpo(desligada).get("ativa").asBoolean()).isFalse();
		assertThat(corpo(desligada).get("ligada_em").asString()).isEqualTo(primeira);
		assertThat(configuracao().get("servicos").size()).isEqualTo(1);
		assertThat(corpo(post(responsavel, "/ligar", null)).get("ligada_em").asString()).as("ligada_em é a da primeira vez").isEqualTo(primeira);
	}

	// --- CAG2.12 ---

	@Test
	void cag2_12_desativar_o_ultimo_profissional_ativo_recusa_com_a_frase_e_nada_muda() {
		long carla = recursoPadrao();
		var r = put(responsavel, "/recursos/" + carla, "{\"ativo\":false}");
		assertThat(status(r)).isEqualTo(422);
		var item = corpo(r).get("detail").get(0);
		assertThat(item.get("loc").toString()).isEqualTo("[\"body\",\"ativo\"]");
		assertThat(item.get("msg").asString()).isEqualTo("A agenda precisa de pelo menos uma pessoa que atende.");
		assertThat(configuracao().get("recursos").get(0).get("ativo").asBoolean()).isTrue();
		// com um segundo profissional ativo, o primeiro pode sair
		post(responsavel, "/recursos", "{\"tipo\":\"profissional\",\"nome\":\"Bia\"}");
		assertThat(status(put(responsavel, "/recursos/" + carla, "{\"ativo\":false}"))).isEqualTo(200);
	}

	// --- CAG2.11 ---

	@Test
	void cag2_11_desativar_com_compromissos_futuros_traz_a_contagem_e_nao_mexe_neles() throws Exception {
		long carla = recursoPadrao();
		long limpeza = servico("Limpeza de pele", 60);
		var inicio = LocalDateTime.of(2026, 10, 20, 10, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant();
		long agendaId = Long.parseLong(comoSuperusuario("SELECT id FROM agenda WHERE tenant_id = 2"));
		var marcado = br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(() -> ContextoDoCliente.executar(new IdDoCliente(2),
				() -> operacoes.marcar(new PedidoDeMarcacao(agendaId, limpeza, null, inicio, null, null,
						new PedidoDeMarcacao.Contato(null, "Ana Teste", "5500000000101"), Origem.PAINEL, false, false, "", null,
						new Autor(Origem.PAINEL, RESPONSAVEL)))));
		var antes = comoSuperusuario("SELECT situacao || '|' || inicio || '|' || (SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + marcado.id()
				+ ") FROM agenda_compromisso WHERE id = "
				+ marcado.id());
		var c = configuracao();
		assertThat(c.get("servicos").get(0).get("compromissos_futuros").asInt()).isEqualTo(1);
		assertThat(c.get("recursos").get(0).get("compromissos_futuros").asInt()).isEqualTo(1);
		post(responsavel, "/recursos", "{\"tipo\":\"profissional\",\"nome\":\"Bia\"}");
		assertThat(status(put(responsavel, "/servicos/" + limpeza, "{\"ativo\":false}"))).isEqualTo(200);
		assertThat(status(put(responsavel, "/recursos/" + carla, "{\"ativo\":false}"))).isEqualTo(200);
		var depois = comoSuperusuario("SELECT situacao || '|' || inicio || '|' || (SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + marcado.id()
				+ ") FROM agenda_compromisso WHERE id = "
				+ marcado.id());
		assertThat(depois).isEqualTo(antes);
		assertThat(configuracao().get("servicos").get(0).get("compromissos_futuros").asInt()).isEqualTo(1);
	}

	// --- CAG2.13 ---

	@Test
	void cag2_13_id_de_outro_cliente_e_404_e_recurso_ids_de_outro_cliente_e_422() {
		criarCliente(3, "Clinica Sintetica C", "ativo");
		numeroComBase(3, 301, "");
		String c = usuario(3, 390, "resp.c", Map.of("cliente_config", "editar"));
		ligarAFuncao(3);
		var deC = corpo(get(c, "/configuracao"));
		long recursoDeC = deC.get("recursos").get(0).get("id").asLong();
		long servicoDeC = corpo(post(c, "/servicos", "{\"nome\":\"Do C\",\"duracao_min\":30}")).get("id").asLong();
		configuracao();
		assertThat(status(put(responsavel, "/recursos/" + recursoDeC, "{\"nome\":\"Invasor\"}"))).isEqualTo(404);
		assertThat(status(put(responsavel, "/servicos/" + servicoDeC, "{\"nome\":\"Invasor\"}"))).isEqualTo(404);
		assertThat(status(put(responsavel, "/recursos/987654", "{\"nome\":\"X\"}"))).isEqualTo(404);
		var r = post(responsavel, "/servicos", "{\"nome\":\"X\",\"duracao_min\":30,\"recurso_ids\":[" + recursoDeC + "]}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").get(0).get("loc").get(1).asString()).isEqualTo("recurso_ids");
		assertThat(comoSuperusuario("SELECT nome FROM agenda_servico WHERE id = " + servicoDeC)).isEqualTo("Do C");
		assertThat(comoSuperusuario("SELECT nome FROM agenda_recurso WHERE id = " + recursoDeC)).isNotEqualTo("Invasor");
	}

	// --- CAG2.6 e CAG2.14 pela rota ---

	@Test
	void cag2_6_a_sugestao_nunca_grava_servico_filtra_os_ja_cadastrados_e_registra_o_custo() throws Exception {
		configuracao();
		servico("Limpeza de Pele", 60);
		var resposta = tools.jackson.databind.json.JsonMapper.builder().build()
				.readTree("{\"usage\":{\"input_tokens\":50,\"output_tokens\":10},\"content\":[{\"type\":\"tool_use\","
						+ "\"name\":\"sugerir_servicos\",\"input\":{\"nomes\":[\"limpeza de pele\",\"Design de sobrancelha\"]}}]}");
		when(nuvem.criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class))).thenReturn(resposta);
		long antes = contar("agenda_servico");
		var r = post(responsavel, "/servicos/sugestao", null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("nomes").toString()).isEqualTo("[\"Design de sobrancelha\"]");
		assertThat(corpo(r).get("motivo").isNull()).isTrue();
		assertThat(contar("agenda_servico")).isEqualTo(antes);
		assertThat(
				comoSuperusuario("SELECT count(*) FROM uso WHERE tenant_id = 2 AND tipo = 'agenda_sugestao' AND conversa_id IS NULL AND tokens_entrada = 50"))
				.isEqualTo("1");
	}

	@Test
	void cag2_14_a_sexta_sugestao_na_mesma_hora_responde_429_sem_chamar_o_modelo_e_a_falha_responde_503() throws Exception {
		configuracao();
		when(nuvem.criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class))).thenThrow(new java.io.IOException("fora do ar"));
		for (int i = 0; i < 5; i++) {
			var r = post(responsavel, "/servicos/sugestao", null);
			assertThat(status(r)).isEqualTo(503);
			assertThat(corpo(r).get("detail").asString()).isEqualTo("Não deu para sugerir agora. Digite os serviços ou tente de novo.");
		}
		var sexta = post(responsavel, "/servicos/sugestao", null);
		assertThat(status(sexta)).isEqualTo(429);
		assertThat(corpo(sexta).get("detail").asString()).isEqualTo("Você já pediu 5 sugestões na última hora. Digite os serviços ou tente mais tarde.");
		org.mockito.Mockito.verify(nuvem, org.mockito.Mockito.times(5)).criar(any(JsonNode.class), any(ClienteAnthropic.Cancelavel.class));
	}

	@Test
	void cag2_6_sem_a_secao_servicos_e_precos_nao_chama_o_modelo_e_nao_grava_uso() throws Exception {
		configuracao();
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE atendimento_config SET ia_base = 'só endereço' WHERE numero_id = 201");
		var r = post(responsavel, "/servicos/sugestao", null);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("nomes").size()).isZero();
		assertThat(corpo(r).get("motivo").asString()).isEqualTo("sem_servicos_na_base");
		org.mockito.Mockito.verifyNoInteractions(nuvem);
		assertThat(comoSuperusuario("SELECT count(*) FROM uso WHERE tenant_id = 2 AND tipo = 'agenda_sugestao'")).isEqualTo("0");
	}

	@Test
	void cag5_9_modelo_invalido_da_422_no_campo_e_o_valido_e_gravado_aparado() {
		configuracao();
		String[][] ruins = {{"texto_confirmacao", "Oi {nome}, às {hora}", "o texto precisa ter {dia} e {hora}"},
				{"texto_lembrete", "Oi {dia}", "o texto precisa ter {dia} e {hora}"},
				{"texto_confirmacao", "Oi {dia} {hora} {cpf}", "a chave {cpf} não existe"},
				{"texto_lembrete", "Oi {dia} {hora} {nome", "tem uma chave { sem fechar"},
				{"texto_lembrete", "Oi {dia} {hora} nome}", "tem uma chave } sem abrir"},
				{"texto_confirmacao", "{dia} {hora} " + "a".repeat(290), "informe de 1 a 300 caracteres"}};
		for (String[] ruim : ruins) {
			var r = put(responsavel, "/configuracao", "{\"" + ruim[0] + "\":\"" + ruim[1] + "\"}");
			assertThat(status(r)).as(ruim[1]).isEqualTo(422);
			assertThat(texto(r)).contains(ruim[0]).contains(ruim[2]);
		}
		var ok = put(responsavel, "/configuracao",
				"{\"texto_confirmacao\":\"  Oi {nome}! {servico} {dia}, {hora}, com {profissional} ({negocio}).  \",\"aviso_sem_confirmacao_hora\":\"09:10\"}");
		assertThat(status(ok)).as(texto(ok)).isEqualTo(200);
		assertThat(corpo(ok).get("agenda").get("texto_confirmacao").asString())
				.isEqualTo("Oi {nome}! {servico} {dia}, {hora}, com {profissional} ({negocio}).");
		assertThat(corpo(ok).get("agenda").get("aviso_sem_confirmacao_hora").asString()).isEqualTo("09:10");
		var hora = put(responsavel, "/configuracao", "{\"aviso_sem_confirmacao_hora\":\"25:00\"}");
		assertThat(status(hora)).isEqualTo(422);
		assertThat(texto(hora)).contains("aviso_sem_confirmacao_hora");
	}

	@Test
	void texto_so_de_espacos_limpa_o_texto_em_vez_de_virar_vazio() {
		configuracao();
		var r = put(responsavel, "/configuracao", "{\"texto_confirmacao\":\"Olá {dia} {hora}\",\"texto_lembrete\":\"Oi {dia} {hora}\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var limpo = put(responsavel, "/configuracao", "{\"texto_confirmacao\":\"   \",\"texto_lembrete\":\"\"}");
		assertThat(status(limpo)).as(texto(limpo)).isEqualTo(200);
		assertThat(corpo(limpo).get("agenda").get("texto_confirmacao").isNull()).isTrue();
		assertThat(corpo(limpo).get("agenda").get("texto_lembrete").isNull()).isTrue();
		var nota = post(responsavel, "/servicos", "{\"nome\":\"X\",\"duracao_min\":30,\"nota_para_ia\":\"  \"}");
		assertThat(status(nota)).isEqualTo(201);
		assertThat(corpo(nota).get("nota_para_ia").isNull()).isTrue();
	}
}
