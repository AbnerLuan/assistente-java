package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.camadas.MontagemDoContexto;
import br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas;
import br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas.ModeloParaPublicar;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec I3 (CAI3.2 e CAI3.3): o bloco "IA (avançado)" da ficha. O número aplicou a versão do modelo publicada; a equipe publica uma versão nova; {@code GET .../agente} mostra a
 * diferença (o que o "Aplicar" atualiza e o que o cliente escreveu e fica), {@code POST .../agente/aplicar} só atualiza o que o cliente não mudou e a prévia do contexto é o
 * que a IA recebe. Só a equipe alcança; sem a chave do nicho as rotas respondem 404 (coberto por {@code AgenteDoClienteDesligadoTest}).
 */
@TestPropertySource(properties = {"assistente.modelo-de-nicho.ativo=true", "assistente.retomada.ativo=true"})
@Timeout(300)
class AgenteDoClienteTest extends BaseDoNicho {

	private static final String ROTA = "/api/atendimento/numeros/%d/agente";
	private static final String INSTRUCOES_NOVAS = "INSTRUCOES-DA-VERSAO-NOVA";
	private static final String BASE_NOVA = "BASE-DA-VERSAO-NOVA";
	private static final String BASE_DO_CLIENTE = "Serviços do cliente: o que ele mesmo escreveu.";
	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Autowired
	private PublicacaoDasCamadas publicacao;
	@Autowired
	private MontagemDoContexto montagem;

	private int aplicada;
	private int publicada;

	private static String para(int versao) {
		return "{\"para\":" + versao + "}";
	}

	@BeforeEach
	void numeroComOModeloAplicado() {
		numeroComoNovo(numA);
		assertThat(status(aplicar(numA, "{\"nicho\":\"estetica\"}"))).isEqualTo(200);
		aplicada = versaoPublicada;
	}

	/** Publica uma versão nova do modelo com o que o teste muda (instruções, base e mensagem), repetindo o resto. */
	private int publicarVersaoNova() {
		return publicarVersaoNova(INSTRUCOES_NOVAS, "Mensagem nova ao passar para a equipe.", null);
	}

	/** Com {@code retomadaNova} (JSON), troca as retomadas da versão nova; senão repete as do modelo. */
	private int publicarVersaoNova(String instrucoes, String mensagem, String retomadaNova) {
		var m = modelos.modelo("estetica").orElseThrow();
		var secao = JSON.createObjectNode().put("chave", "base").put("titulo", "Base de conhecimento").put("texto", BASE_NOVA);
		var retomadas = JSON.createArrayNode();
		m.tentativas().forEach(t -> retomadas.addObject().put("apos_dias", t.aposDias()).put("texto", t.texto()));
		publicada = publicacao.publicarSegmento("estetica",
				new ModeloParaPublicar(m.nome(), m.regras(), instrucoes, JSON.createArrayNode().add(secao).toString(),
						retomadaNova == null ? retomadas.toString() : retomadaNova, mensagem, "{}"),
				"versão nova do teste", 1L);
		return publicada;
	}

	private JsonNode estado() {
		var r = get(ROTA.formatted(numA), tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		return json(r);
	}

	@Test
	void cai3_2_sem_modelo_novo_nao_ha_atualizacao_e_os_ajustes_vem_com_o_padrao() {
		var e = estado();
		assertThat(e.path("segmento").asString()).isEqualTo("estetica");
		assertThat(e.path("versao_do_cliente").asInt()).isEqualTo(aplicada);
		assertThat(e.path("versao_publicada").asInt()).isEqualTo(aplicada);
		assertThat(e.path("atualizacao").isNull()).isTrue();
		assertThat(e.path("ajustes").path("padrao").path("max_turnos_ia").asInt()).isEqualTo(12);
		assertThat(e.path("ajustes").path("proprios").path("max_turnos_ia").isNull()).as("vazio = padrão").isTrue();
		var estadoDoAplicar = post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(aplicada));
		assertThat(status(estadoDoAplicar)).as("já está na versão publicada").isEqualTo(409);
	}

	@Test
	void cai3_2_a_ficha_mostra_a_diferenca_e_o_aplicar_so_atualiza_o_que_o_cliente_nao_mudou() {
		jdbc.sql("UPDATE atendimento_config SET ia_base = ? WHERE numero_id = ?").params(BASE_DO_CLIENTE, numA).update();
		int nova = publicarVersaoNova();

		var e = estado();
		assertThat(e.path("versao_do_cliente").asInt()).isEqualTo(aplicada);
		assertThat(e.path("versao_publicada").asInt()).isEqualTo(nova);
		var dif = e.path("atualizacao").path("diferencas");
		assertThat(e.path("atualizacao").path("de").asInt()).isEqualTo(aplicada);
		assertThat(e.path("atualizacao").path("para").asInt()).isEqualTo(nova);
		assertThat(situacao(dif, "ia_instrucoes")).isEqualTo("atualiza");
		assertThat(situacao(dif, "mensagem_transferencia")).isEqualTo("atualiza");
		assertThat(situacao(dif, "ia_base")).as("o cliente escreveu a dele").isEqualTo("mantem");
		assertThat(situacao(dif, "retomada")).as("a retomada não mudou na versão nova").isNull();

		var r = post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(publicada));
		assertThat(status(r)).isEqualTo(200);
		assertThat(json(r).path("versao").asInt()).isEqualTo(nova);
		assertThat(json(r).path("atualizados").toString()).isEqualTo("[\"ia_instrucoes\",\"mensagem_transferencia\"]");
		assertThat(json(r).path("mantidos").toString()).isEqualTo("[\"ia_base\"]");
		var linha = linhaDaConfig(numA);
		assertThat(linha.get("ia_instrucoes")).isEqualTo(INSTRUCOES_NOVAS);
		assertThat(linha.get("mensagem_transferencia")).isEqualTo("Mensagem nova ao passar para a equipe.");
		assertThat(linha.get("ia_base")).as("o que o cliente escreveu fica").isEqualTo(BASE_DO_CLIENTE);
		assertThat(((Number) linha.get("nicho_versao")).intValue()).isEqualTo(nova);

		// de novo: já está na versão publicada, nada muda
		assertThat(status(post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(publicada)))).isEqualTo(409);
		assertThat(estado().path("atualizacao").isNull()).isTrue();
	}

	@Test
	void cai3_2_sem_o_cliente_ter_mexido_o_aplicar_atualiza_tudo_o_que_mudou() {
		int nova = publicarVersaoNova();
		var r = post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(publicada));
		assertThat(status(r)).isEqualTo(200);
		assertThat(json(r).path("atualizados").toString()).isEqualTo("[\"ia_instrucoes\",\"ia_base\",\"mensagem_transferencia\"]");
		assertThat(json(r).path("mantidos").size()).isZero();
		assertThat(linhaDaConfig(numA).get("ia_base")).isEqualTo(BASE_NOVA);
		assertThat(((Number) linhaDaConfig(numA).get("nicho_versao")).intValue()).isEqualTo(nova);
	}

	@Test
	void o_historico_mostra_quem_aplicou_o_modelo_e_a_atualizacao() {
		publicarVersaoNova();
		assertThat(status(post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(publicada)))).isEqualTo(200);
		var historico = estado().path("historico");
		assertThat(historico.toString()).contains("Atualização do modelo aplicada").contains("Modelo aplicado");
		assertThat(historico.get(0).path("quando").asString()).isNotBlank();
		assertThat(historico.get(0).path("quem").asString()).isNotBlank();
	}

	@Test
	void cai3_3_a_previa_da_ficha_e_o_que_a_ia_recebe() {
		jdbc.sql("UPDATE atendimento_config SET ia_base = ? WHERE numero_id = ?").params(BASE_DO_CLIENTE, numA).update();
		publicarVersaoNova();
		assertThat(status(post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(publicada)))).isEqualTo(200);
		var previa = json(get("/api/atendimento/numeros/" + numA + "/contexto", tokenDoDono()));
		var recebido = montagem.montar(configs.config(numA));
		assertThat(previa.path("system").toString()).isEqualTo(JSON.writeValueAsString(recebido.system()));
		assertThat(previa.path("system").toString()).contains(INSTRUCOES_NOVAS).contains(BASE_DO_CLIENTE).doesNotContain(BASE_NOVA);
		assertThat(previa.path("segmento_versao").asInt()).isEqualTo(versaoPublicada + 1);
	}

	@Test
	void so_a_equipe_alcanca_e_o_numero_precisa_existir() {
		long usuario = criarUsuario("editor", java.util.Map.of("atendimento_config", "editar"));
		assertThat(status(get(ROTA.formatted(numA), null))).isEqualTo(401);
		assertThat(status(get(ROTA.formatted(numA), tokenDoUsuario(usuario)))).isEqualTo(403);
		assertThat(status(post(ROTA.formatted(numA) + "/aplicar", tokenDoUsuario(usuario), para(1)))).isEqualTo(403);
		assertThat(status(get(ROTA.formatted(999999), tokenDoDono()))).isEqualTo(404);
		assertThat(status(get("/api/atendimento/numeros/abc/agente", tokenDoDono()))).isEqualTo(422);
	}

	@Test
	void numero_sem_modelo_aplicado_nao_tem_o_que_atualizar() {
		numeroComoNovo(numA);
		var e = estado();
		assertThat(e.path("segmento").isNull()).isTrue();
		assertThat(e.path("atualizacao").isNull()).isTrue();
		assertThat(status(post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(1)))).isEqualTo(404);
	}

	@Test
	void um_texto_novo_com_marcador_recusa_o_aplicar_inteiro_sem_gravar_nada() {
		jdbc.sql("UPDATE atendimento_config SET ia_base = ? WHERE numero_id = ?").params(BASE_DO_CLIENTE, numA).update();
		int nova = publicarVersaoNova("Instruções novas [A ESCREVER]", "Mensagem nova.", null);
		var antes = linhaDaConfig(numA);
		var r = post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(nova));
		assertThat(status(r)).isEqualTo(422);
		assertThat(json(r).path("detail").asString()).isEqualTo("modelo_incompleto: ia_instrucoes");
		assertThat(linhaDaConfig(numA)).as("nada foi gravado, nem a versão").isEqualTo(antes);
	}

	@Test
	void marcador_so_na_retomada_tambem_recusa_antes_de_gravar() {
		int nova = publicarVersaoNova(INSTRUCOES_NOVAS, "Mensagem nova.", "[{\"apos_dias\":1,\"texto\":\"Oi [A ESCREVER]\"}]");
		var antes = linhaDaConfig(numA);
		var r = post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(nova));
		assertThat(status(r)).isEqualTo(422);
		assertThat(json(r).path("detail").asString()).isEqualTo("modelo_incompleto: retomada");
		assertThat(linhaDaConfig(numA)).as("nem as instruções nem a mensagem, que estavam sem marcador, foram trocadas").isEqualTo(antes);
	}

	@Test
	void o_aplicar_recusa_quando_a_versao_publicada_mudou_depois_da_ficha() {
		int vista = publicarVersaoNova();
		int outra = publicarVersaoNova("Outras instruções", "Outra mensagem.", null);
		assertThat(outra).isEqualTo(vista + 1);
		var antes = linhaDaConfig(numA);
		var r = post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(vista));
		assertThat(status(r)).isEqualTo(409);
		assertThat(json(r).path("detail").asString()).isEqualTo("versao_mudou");
		assertThat(linhaDaConfig(numA)).isEqualTo(antes);
		assertThat(status(post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), para(outra)))).isEqualTo(200);
	}

	@Test
	void o_aplicar_sem_a_versao_no_corpo_e_422() {
		publicarVersaoNova();
		assertThat(status(post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), "{}"))).isEqualTo(422);
		assertThat(status(post(ROTA.formatted(numA) + "/aplicar", tokenDoDono(), "{\"para\":\"x\"}"))).isEqualTo(422);
	}

	private static String situacao(JsonNode diferencas, String campo) {
		for (JsonNode d : diferencas) {
			if (campo.equals(d.path("campo").asString())) {
				return d.path("situacao").asString();
			}
		}
		return null;
	}
}
