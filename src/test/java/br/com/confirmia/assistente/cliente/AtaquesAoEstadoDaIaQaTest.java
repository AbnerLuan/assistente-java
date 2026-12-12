package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * QA do lote 3 (spec X, X10 a X13): ataques ao que o cliente lê e escreve. Fuso do término do acompanhado, isolamento entre clientes nas rotas novas, retomada só leitura,
 * contagem de passagens (só IA/sistema) nas bordas e {@code ia_pausada_no_periodo} nos limites. Hoje é quinta 15/10/2026 14:30 (Brasília); o período de 7 dias é 09/10 a 15/10.
 * Nenhum dado real.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.relatorios.ativo=true", "assistente.retomada.ativo=true",
		"assistente.proximo-passo.ativo=true"})
class AtaquesAoEstadoDaIaQaTest extends BaseDoPainelDoCliente {

	private static final long NUMERO = 201;
	private static final long NUMERO_DE_A = 101;
	private static final String JID = "55429999922%02d@s.whatsapp.net";

	private String token;

	@BeforeEach
	void cenario() {
		var funcoes = new LinkedHashMap<>(funcoesDoCliente());
		funcoes.put("cliente_config", "editar");
		funcoes.put("cliente_relatorio", "ver");
		token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoes);
		numeroDoCliente(2, NUMERO, "atend-b1", "conectado");
		numeroDoCliente(1, NUMERO_DE_A, "atend-a1", "conectado");
	}

	private static void sql(long cliente, String... comandos) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos);
	}

	private static void conversa(long cliente, long numero, long id, int indice) {
		String jid = String.format(JID, indice);
		sql(cliente, "INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + id + ", " + numero + ", '" + jid + "', 'Contato " + id
				+ "', 'individual', '2026-10-14T20:00:00')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + id + ", 'humano', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + id + ", '" + jid + "', 'user', 'oi', '2026-10-14T20:00:00')");
	}

	private static void passagem(long cliente, long conversa, String origem, String dados, String quando) {
		sql(cliente, "INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES (" + conversa
				+ ", 'estado_alterado', 'ia', 'humano', " + (origem == null ? "NULL" : "'" + origem + "'") + ", '" + dados + "'::jsonb, '" + quando + "')");
	}

	private JsonNode json(String url) {
		var r = obterFora(url, token);
		assertThat(status(r)).as(url + " " + texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private JsonNode inicio() {
		return json("/api/cliente/inicio?dias=7");
	}

	private JsonNode indicadores() {
		return json("/api/cliente/indicadores?desde=2026-10-09&ate=2026-10-15");
	}

	// ---------------------------------------------------------------- acompanhado_ate x fuso

	/** CAX11.2: a data do término é a do fuso do número, não a de Brasília: 23:30 de Brasília é o dia seguinte em Tóquio. */
	@Test
	void qa_cax11_2_o_termino_vira_o_dia_no_fuso_do_numero() {
		sql(2, "UPDATE atendimento_config SET modo = 'sombra', fuso = 'Asia/Tokyo', acompanhado_ate = '2026-10-20T23:30:00-03' WHERE numero_id = " + NUMERO);
		var saida = json("/api/cliente/atendimento/" + NUMERO);
		assertThat(saida.get("acompanhado_ate").asString()).startsWith("2026-10-21T11:30:00");
	}

	@Test
	void qa_cax11_2_o_termino_volta_o_dia_num_fuso_atras_de_brasilia() {
		sql(2, "UPDATE atendimento_config SET modo = 'sombra', fuso = 'America/Manaus', acompanhado_ate = '2026-10-20T00:30:00-03' WHERE numero_id = "
				+ NUMERO);
		assertThat(json("/api/cliente/atendimento/" + NUMERO).get("acompanhado_ate").asString()).startsWith("2026-10-19T23:30:00");
	}

	/** Fuso inválido ou vazio no banco nunca derruba a leitura da tela: devolve a data da instalação. */
	@Test
	void qa_cax11_2_fuso_invalido_ou_vazio_nao_derruba_a_leitura() {
		for (String fuso : new String[]{"Marte/Fobos", "", "  ", "UTC+99", "../../etc"}) {
			sql(2, "UPDATE atendimento_config SET modo = 'sombra', fuso = '" + fuso + "', acompanhado_ate = '2026-10-20T10:00:00-03' WHERE numero_id = "
					+ NUMERO);
			var r = obterFora("/api/cliente/atendimento/" + NUMERO, token);
			assertThat(status(r)).as("fuso '" + fuso + "': " + texto(r)).isEqualTo(200);
			assertThat(corpo(r).get("acompanhado_ate").asString()).as("fuso '" + fuso + "'").startsWith("2026-10-20T10:00:00");
		}
	}

	/** Limite: o término exatamente agora (ligar + 7 dias) segue acompanhado, com a data, sem nada mudar sozinho. */
	@Test
	void qa_cax11_3_termino_exatamente_agora_segue_acompanhado_e_com_data() {
		sql(2, "UPDATE atendimento_config SET modo = 'sombra', acompanhado_ate = '2026-10-15T14:30:00-03' WHERE numero_id = " + NUMERO);
		var saida = json("/api/cliente/atendimento/" + NUMERO);
		assertThat(saida.get("como_responde").asString()).isEqualTo("acompanhado");
		assertThat(saida.get("acompanhado_ate").asString()).startsWith("2026-10-15T14:30:00");
		assertThat(comoSuperusuario("SELECT modo FROM atendimento_config WHERE numero_id = " + NUMERO)).isEqualTo("sombra");
	}

	/** Sombra legada sem data (linha criada fora da V52): a leitura devolve o campo nulo e nunca estoura. */
	@Test
	void qa_cax11_2_sombra_sem_data_devolve_nulo_sem_estourar() {
		sql(2, "UPDATE atendimento_config SET modo = 'sombra', acompanhado_ate = NULL WHERE numero_id = " + NUMERO);
		var saida = json("/api/cliente/atendimento/" + NUMERO);
		assertThat(saida.get("como_responde").asString()).isEqualTo("acompanhado");
		assertThat(saida.has("acompanhado_ate")).isTrue();
		assertThat(saida.get("acompanhado_ate").isNull()).isTrue();
	}

	/** O cliente nunca coloca nem tira o número do acompanhado, nem escolhe a data: o PUT com modo/acompanhado_ate/retomada não grava nada disso. */
	@Test
	void qa_cax11_1_o_cliente_nao_escreve_modo_data_nem_retomada() {
		sql(2, "UPDATE atendimento_config SET modo = 'sombra', acompanhado_ate = '2026-10-20T10:00:00-03' WHERE numero_id = " + NUMERO);
		String[] corpos = {"{\"como_responde\":\"ia_primeiro\"}", "{\"modo\":\"ia_primeiro\"}", "{\"acompanhado_ate\":\"2099-01-01T00:00:00\"}",
				"{\"retomada\":{\"estado\":\"ligada\"}}", "{\"como_responde\":\"desligado\",\"acompanhado_ate\":null}"};
		for (String corpoPut : corpos) {
			var r = pedirFora("PUT", "/api/cliente/atendimento/" + NUMERO, token, corpoPut);
			assertThat(status(r)).as(corpoPut + " -> " + texto(r)).isLessThan(500);
			assertThat(comoSuperusuario("SELECT modo FROM atendimento_config WHERE numero_id = " + NUMERO)).as(corpoPut).isEqualTo("sombra");
			assertThat(comoSuperusuario(
					"SELECT to_char(acompanhado_ate AT TIME ZONE 'America/Sao_Paulo', 'YYYY-MM-DD\"T\"HH24:MI') FROM atendimento_config WHERE numero_id = "
							+ NUMERO))
					.as(corpoPut).isEqualTo("2026-10-20T10:00");
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM retomada_config WHERE numero_id = " + NUMERO)).isEqualTo("0");
	}

	/** O cliente não coloca o número em sombra pelo PUT: recusado, o modo e a data não mudam. */
	@Test
	void qa_cax11_1_o_cliente_nao_liga_o_acompanhado_pelo_put() {
		for (String corpoPut : new String[]{"{\"como_responde\":\"sombra\"}", "{\"como_responde\":\"acompanhado\"}", "{\"como_responde\":\"Sombra\"}"}) {
			var r = pedirFora("PUT", "/api/cliente/atendimento/" + NUMERO, token, corpoPut);
			assertThat(status(r)).as(corpoPut + " -> " + texto(r)).isBetween(400, 499);
			assertThat(comoSuperusuario("SELECT modo FROM atendimento_config WHERE numero_id = " + NUMERO)).as(corpoPut).isEqualTo("ia_primeiro");
			assertThat(comoSuperusuario("SELECT acompanhado_ate FROM atendimento_config WHERE numero_id = " + NUMERO)).as(corpoPut).isNull();
		}
	}

	/** Cópia de configuração para um número em sombra, e de um número em sombra: o modo e a data não mudam nem vazam. */
	@Test
	void qa_cax11_1_copiar_de_numero_em_sombra_nao_leva_o_acompanhado() {
		numeroDoCliente(2, 202, "atend-b2", "conectado");
		sql(2, "UPDATE atendimento_config SET modo = 'sombra', acompanhado_ate = '2026-10-20T10:00:00-03' WHERE numero_id = " + NUMERO);
		var r = pedirFora("POST", "/api/cliente/atendimento/202/copiar-de/" + NUMERO, token, null);
		assertThat(status(r)).as(texto(r)).isLessThan(500);
		assertThat(comoSuperusuario("SELECT modo FROM atendimento_config WHERE numero_id = 202")).isEqualTo("ia_primeiro");
		assertThat(comoSuperusuario("SELECT acompanhado_ate FROM atendimento_config WHERE numero_id = 202")).isNull();
		// e para o número acompanhado como destino: continua em sombra com a mesma data
		sql(2, "UPDATE atendimento_config SET modo = 'desligado' WHERE numero_id = 202");
		var volta = pedirFora("POST", "/api/cliente/atendimento/" + NUMERO + "/copiar-de/202", token, null);
		assertThat(status(volta)).as(texto(volta)).isLessThan(500);
		assertThat(comoSuperusuario("SELECT modo FROM atendimento_config WHERE numero_id = " + NUMERO)).isEqualTo("sombra");
		assertThat(comoSuperusuario("SELECT acompanhado_ate IS NOT NULL FROM atendimento_config WHERE numero_id = " + NUMERO)).isEqualTo("t");
	}

	// ---------------------------------------------------------------- isolamento entre clientes

	@Test
	void qa_isolamento_cliente_b_nao_le_nem_grava_o_numero_do_cliente_a() {
		sql(1, "UPDATE atendimento_config SET modo = 'sombra', acompanhado_ate = '2026-10-20T10:00:00-03' WHERE numero_id = " + NUMERO_DE_A);
		var leitura = obterFora("/api/cliente/atendimento/" + NUMERO_DE_A, token);
		assertThat(status(leitura)).as(texto(leitura)).isEqualTo(404);
		assertThat(texto(leitura)).doesNotContain("2026-10-20").doesNotContain("acompanhado_ate").doesNotContain("retomada");
		var grava = pedirFora("PUT", "/api/cliente/atendimento/" + NUMERO_DE_A, token, "{\"instrucoes\":\"x\"}");
		assertThat(status(grava)).as("PUT: " + texto(grava)).isEqualTo(404);
		var copia = pedirFora("POST", "/api/cliente/atendimento/" + NUMERO + "/copiar-de/" + NUMERO_DE_A, token, null);
		assertThat(status(copia)).as("copiar de A: " + texto(copia)).isEqualTo(404);
		var copiaInversa = pedirFora("POST", "/api/cliente/atendimento/" + NUMERO_DE_A + "/copiar-de/" + NUMERO, token, null);
		assertThat(status(copiaInversa)).as("copiar para A: " + texto(copiaInversa)).isEqualTo(404);
		assertThat(comoSuperusuario("SELECT modo FROM atendimento_config WHERE numero_id = " + NUMERO_DE_A)).isEqualTo("sombra");
	}

	@Test
	void qa_isolamento_numero_de_a_nao_entra_em_indicadores_inicio_nem_pausa_de_b() {
		// A tem passagem e número pausado; B não tem nada: B nunca vê números de A
		sql(1, "UPDATE atendimento_config SET modo = 'desligado', atualizado_em = '2026-10-01T00:00:00' WHERE numero_id = " + NUMERO_DE_A);
		conversa(1, NUMERO_DE_A, 900, 90);
		passagem(1, 900, "ia", "{}", "2026-10-14T21:00:00");
		assertThat(inicio().get("passadas_para_a_equipe").asLong()).isZero();
		assertThat(inicio().get("ia_pausada_no_periodo").asBoolean()).as("B tem IA ligada; a pausa de A não conta").isFalse();
		assertThat(indicadores().get("transferencias").get("total").asLong()).isZero();
		// pedir o número de A pelo filtro: não vaza nem 500
		var r = obterFora("/api/cliente/inicio?dias=7&numero_id=" + NUMERO_DE_A, token);
		assertThat(status(r)).as(texto(r)).isIn(200, 404, 422);
		if (status(r) == 200) {
			assertThat(corpo(r).get("passadas_para_a_equipe").asLong()).isZero();
			assertThat(corpo(r).get("ia_pausada_no_periodo").asBoolean()).isFalse();
		}
	}

	@Test
	void qa_isolamento_a_contagem_da_retomada_e_so_do_proprio_cliente() {
		sql(2, "INSERT INTO retomada_config (numero_id, ligada, tentativas_json, atualizado_em) VALUES (" + NUMERO
				+ ", true, '[{\"apos_dias\":2,\"texto\":\"a\"}]'::jsonb, '2026-10-01T00:00:00')");
		sql(1, "INSERT INTO retomada_config (numero_id, ligada, tentativas_json, atualizado_em) VALUES (" + NUMERO_DE_A
				+ ", true, '[{\"apos_dias\":9,\"texto\":\"segredo-de-a\"}]'::jsonb, '2026-10-01T00:00:00')");
		for (int i = 0; i < 3; i++) {
			conversa(1, NUMERO_DE_A, 800 + i, 80 + i);
			sql(1, "INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em, enviada_em) VALUES (" + (800 + i)
					+ ", '2026-10-05T10:00:00', 1, 'enviada', '2026-10-10T10:00:00', '2026-10-10T10:00:05')");
		}
		conversa(2, NUMERO, 810, 81);
		sql(2, "INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em, enviada_em) VALUES (810, '2026-10-05T10:00:00', 1, 'enviada', '2026-10-10T10:00:00', '2026-10-10T10:00:05')");
		var retomada = json("/api/cliente/atendimento/" + NUMERO).get("retomada");
		assertThat(retomada.get("enviadas_30_dias").asLong()).isEqualTo(1);
		assertThat(retomada.get("tentativas_dias")).hasSize(1);
		assertThat(retomada.get("tentativas_dias").get(0).asInt()).isEqualTo(2);
		assertThat(retomada.toString()).doesNotContain("segredo-de-a");
	}

	// ---------------------------------------------------------------- retomada só leitura

	@Test
	void qa_cax11_6_nenhum_metodo_do_cliente_escreve_a_retomada() {
		sql(2, "INSERT INTO retomada_config (numero_id, ligada, tentativas_json, atualizado_em) VALUES (" + NUMERO
				+ ", true, '[{\"apos_dias\":1,\"texto\":\"a\"}]'::jsonb, '2026-10-01T00:00:00')");
		String corpoDeEscrita = "{\"ligada\":false,\"tentativas\":[{\"apos_dias\":1,\"texto\":\"x\"}]}";
		for (String metodo : new String[]{"PUT", "POST", "PATCH", "DELETE"}) {
			for (String rota : new String[]{"/api/atendimento/numeros/" + NUMERO + "/retomada", "/api/cliente/atendimento/" + NUMERO + "/retomada",
					"/api/cliente/retomada/" + NUMERO}) {
				var r = pedirFora(metodo, rota, token, corpoDeEscrita);
				assertThat(status(r)).as(metodo + " " + rota + " -> " + texto(r)).isIn(403, 404, 405);
			}
		}
		assertThat(comoSuperusuario("SELECT ligada::text FROM retomada_config WHERE numero_id = " + NUMERO)).isEqualTo("true");
		assertThat(comoSuperusuario("SELECT tentativas_json::text FROM retomada_config WHERE numero_id = " + NUMERO)).doesNotContain("\"x\"");
		// a leitura da equipe também é negada à sessão do cliente
		assertThat(status(obterFora("/api/atendimento/numeros/" + NUMERO + "/retomada", token))).isEqualTo(403);
	}

	@Test
	void qa_cax11_6_sem_token_ou_so_com_ver_a_configuracao_nao_grava_nem_lista() {
		assertThat(status(obterFora("/api/cliente/atendimento/" + NUMERO, null))).isEqualTo(401);
		assertThat(status(obterFora("/api/cliente/atendimento/" + NUMERO, "token.falso.curto"))).isEqualTo(401);
		var soVer = new LinkedHashMap<>(funcoesDoCliente());
		soVer.put("cliente_config", "ver");
		String tokenDeLeitura = usuarioDoCliente(2, 291, "leitor.b", soVer);
		assertThat(status(obterFora("/api/cliente/atendimento/" + NUMERO, tokenDeLeitura))).isEqualTo(200);
		var put = pedirFora("PUT", "/api/cliente/atendimento/" + NUMERO, tokenDeLeitura, "{\"agrupamento_s\":9}");
		assertThat(status(put)).isEqualTo(403);
		var semFuncao = usuarioDoCliente(2, 292, "sem.config", funcoesDoCliente());
		assertThat(status(obterFora("/api/cliente/atendimento/" + NUMERO, semFuncao))).isEqualTo(403);
	}

	// ---------------------------------------------------------------- passagens (DXL3.5)

	/** A IA passa e depois a equipe assume a mesma conversa: 1 passagem e 1 assumida, nunca 2 passagens. */
	@Test
	void qa_cax12_3_ia_passou_e_equipe_assumiu_a_mesma_conversa() {
		conversa(2, NUMERO, 600, 1);
		passagem(2, 600, "ia", "{}", "2026-10-14T21:00:00");
		passagem(2, 600, "atendente_mensagem", "{}", "2026-10-14T21:05:00");
		passagem(2, 600, "painel", "{}", "2026-10-14T21:06:00");
		var cliente = indicadores().get("transferencias");
		assertThat(cliente.get("total").asLong()).isEqualTo(1);
		assertThat(cliente.get("conversas").asLong()).isEqualTo(1);
		assertThat(cliente.get("assumidas_pela_equipe").get("total").asLong()).isEqualTo(2);
		assertThat(cliente.get("assumidas_pela_equipe").get("conversas").asLong()).isEqualTo(1);
		assertThat(inicio().get("passadas_para_a_equipe").asLong()).isEqualTo(1);
		assertThat(inicio().get("passadas_em_conversas").asLong()).isEqualTo(1);
	}

	/** Origens estranhas (nula, desconhecida, com acento, maiúscula) nunca contam como passagem da IA e nunca derrubam a leitura. */
	@Test
	void qa_cax12_1_origem_nula_ou_desconhecida_nao_vira_passagem_nem_500() {
		String[] origens = {"", "IA", "Sistema", "api", "humano", "atendente", "atendente_mensagem ", "ação"};
		for (int i = 0; i < origens.length; i++) {
			conversa(2, NUMERO, 620 + i, 10 + i);
			passagem(2, 620 + i, origens[i], "{}", "2026-10-14T21:00:00");
		}
		var r = obterFora("/api/cliente/inicio?dias=7", token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("passadas_para_a_equipe").asLong()).as("nenhuma dessas origens é a IA nem o sistema").isZero();
		assertThat(status(obterFora("/api/cliente/indicadores?desde=2026-10-09&ate=2026-10-15", token))).isEqualTo(200);
	}

	/** dados_json do sistema com motivo estranho: unicode, número, nulo, ausente. A leitura do Início não pode virar 500 por um evento. */
	@Test
	void qa_cax12_3_dados_do_sistema_malformados_nao_derrubam_o_inicio() {
		String[] dados = {"{\"motivo\":\"limite_hora\"}", "{\"motivo\":\"motívo-inédito-あ\"}", "{\"motivo\":null}", "{\"motivo\":42}", "{}"};
		var falharam = new java.util.ArrayList<String>();
		for (int i = 0; i < dados.length; i++) {
			conversa(2, NUMERO, 640 + i, 30 + i);
			passagem(2, 640 + i, "sistema", dados[i].replace("'", "''"), "2026-10-14T21:00:00");
			if (status(obterFora("/api/cliente/inicio?dias=7", token)) != 200) {
				falharam.add(dados[i]);
			}
			sql(2, "DELETE FROM atendimento_evento WHERE conversa_id = " + (640 + i));
		}
		assertThat(falharam).as("dados_json do sistema que derrubam o Início com 500").isEmpty();
	}

	/** Bordas do período: 09/10 00:00:00 conta; 08/10 23:59:59 e 16/10 00:00:00 não. */
	@Test
	void qa_cax12_3_bordas_do_periodo_na_contagem_de_passagens() {
		String[] quando = {"2026-10-08T23:59:59", "2026-10-09T00:00:00", "2026-10-15T23:59:59", "2026-10-16T00:00:00"};
		for (int i = 0; i < quando.length; i++) {
			conversa(2, NUMERO, 660 + i, 50 + i);
			passagem(2, 660 + i, "ia", "{}", quando[i]);
		}
		assertThat(indicadores().get("transferencias").get("total").asLong()).as("só 09/10 00:00:00 e 15/10 23:59:59").isEqualTo(2);
	}

	/** Com o número escolhido, só as passagens dele; as de outro número do mesmo cliente ficam fora. */
	@Test
	void qa_cax12_3_filtro_por_numero_so_conta_as_passagens_dele() {
		numeroDoCliente(2, 202, "atend-b2", "conectado");
		conversa(2, NUMERO, 680, 70);
		passagem(2, 680, "ia", "{}", "2026-10-14T21:00:00");
		conversa(2, 202, 681, 71);
		passagem(2, 681, "ia", "{}", "2026-10-14T21:00:00");
		passagem(2, 681, "ia", "{}", "2026-10-14T22:00:00");
		assertThat(json("/api/cliente/inicio?dias=7&numero_id=" + NUMERO).get("passadas_para_a_equipe").asLong()).isEqualTo(1);
		assertThat(json("/api/cliente/inicio?dias=7&numero_id=202").get("passadas_para_a_equipe").asLong()).isEqualTo(2);
		assertThat(inicio().get("passadas_para_a_equipe").asLong()).isEqualTo(3);
	}

	// ---------------------------------------------------------------- ia_pausada_no_periodo nos limites

	private JsonNode pausada() {
		return inicio().get("ia_pausada_no_periodo");
	}

	@Test
	void qa_cax12_2_limites_da_pausa_no_periodo() {
		sql(2, "UPDATE atendimento_config SET modo = 'desligado', atualizado_em = '2026-10-08T23:59:59' WHERE numero_id = " + NUMERO);
		assertThat(pausada().asBoolean()).as("um segundo antes do período: pausada o período inteiro").isTrue();
		sql(2, "UPDATE atendimento_config SET atualizado_em = '2026-10-09T00:00:00' WHERE numero_id = " + NUMERO);
		assertThat(pausada().asBoolean()).as("exatamente no início do período: na dúvida, não afirma").isFalse();
		sql(2, "UPDATE atendimento_config SET atualizado_em = '2026-10-09T00:00:01' WHERE numero_id = " + NUMERO);
		assertThat(pausada().asBoolean()).isFalse();
	}

	/** Dois números ativos: basta um fora da pausa para o cartão mostrar os números normais. */
	@Test
	void qa_cax12_2_um_numero_pausado_e_outro_nao_nao_afirma_pausa() {
		numeroDoCliente(2, 202, "atend-b2", "conectado");
		sql(2, "UPDATE atendimento_config SET modo = 'desligado', atualizado_em = '2026-10-01T00:00:00' WHERE numero_id = " + NUMERO);
		assertThat(pausada().asBoolean()).as("o 202 está com IA ligada").isFalse();
		sql(2, "UPDATE atendimento_config SET modo = 'desligado', atualizado_em = '2026-10-01T00:00:00' WHERE numero_id = 202");
		assertThat(pausada().asBoolean()).isTrue();
		// com o filtro por número, só o escolhido decide
		sql(2, "UPDATE atendimento_config SET modo = 'sombra' WHERE numero_id = 202");
		assertThat(json("/api/cliente/inicio?dias=7&numero_id=" + NUMERO).get("ia_pausada_no_periodo").asBoolean()).isTrue();
		assertThat(pausada().asBoolean()).isFalse();
	}

	/** Conta sem nenhum número ativo de atendimento: nunca "pausada" (não há o que provar). */
	@Test
	void qa_cax12_2_sem_numero_ativo_nao_afirma_pausa() {
		sql(2, "UPDATE atendimento_config SET modo = 'desligado', atualizado_em = '2026-10-01T00:00:00' WHERE numero_id = " + NUMERO,
				"UPDATE numero SET ativo = false WHERE id = " + NUMERO);
		assertThat(pausada().asBoolean()).isFalse();
	}

	/** O papel "comandos" não entra na conta, e um número inativo pausado não faz o cartão afirmar a pausa dos outros. */
	@Test
	void qa_cax12_2_numero_inativo_e_de_comandos_ficam_fora_da_conta() {
		numeroDoCliente(2, 202, "atend-b2", "conectado");
		sql(2, "UPDATE atendimento_config SET modo = 'desligado', atualizado_em = '2026-10-01T00:00:00' WHERE numero_id = " + NUMERO,
				"UPDATE atendimento_config SET modo = 'ia_primeiro', papel = 'comandos' WHERE numero_id = 202");
		assertThat(pausada().asBoolean()).as("o de comandos não conta").isTrue();
		sql(2, "UPDATE atendimento_config SET papel = 'atendimento' WHERE numero_id = 202", "UPDATE numero SET ativo = false WHERE id = 202");
		assertThat(pausada().asBoolean()).as("o inativo não conta").isTrue();
	}

	/** Período de um dia só e período no passado: a pausa se mede pelo início do período pedido. */
	@Test
	void qa_cax12_2_pausa_depende_do_inicio_do_periodo_pedido() {
		sql(2, "UPDATE atendimento_config SET modo = 'desligado', atualizado_em = '2026-10-10T12:00:00' WHERE numero_id = " + NUMERO);
		assertThat(json("/api/cliente/inicio?dias=7").get("ia_pausada_no_periodo").asBoolean()).as("período de 09/10: mudou dentro").isFalse();
		sql(2, "UPDATE atendimento_config SET atualizado_em = '2026-10-05T12:00:00' WHERE numero_id = " + NUMERO);
		assertThat(json("/api/cliente/inicio?dias=7").get("ia_pausada_no_periodo").asBoolean()).as("período de 09/10: sem mudança dentro").isTrue();
		assertThat(json("/api/cliente/inicio?dias=30").get("ia_pausada_no_periodo").asBoolean()).as("período de 30 dias (desde 16/09): mudou dentro").isFalse();
	}
}
