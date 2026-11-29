package br.com.confirmia.assistente.atendimento.camadas;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.atendimento.BaseDaNuvem;
import br.com.confirmia.assistente.atendimento.IaNaNuvem;
import br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas;
import br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas.ModeloParaPublicar;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * Spec I1, integração com o PostgreSQL de teste: o contexto da IA vem das versões publicadas (CAI1.1 a CAI1.3), a prévia da equipe é o que a IA recebe e a ligação dos
 * números que já tinham nicho continua valendo. A carga da V34 traz a versão 1 (regras fixas e o segmento estética); cada teste devolve o banco a ela ({@code limpar}).
 */
@TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")
@Timeout(300)
class IaEmCamadasTest extends BaseDaNuvem {

	private static final String INSTRUCOES = "INSTRUCOES-DO-TESTE";
	private static final String BASE = "BASE-DO-TESTE";

	@Autowired
	private PublicacaoDasCamadas publicacao;

	private static String arquivo(String caminho) {
		try {
			return Files.readString(Path.of(caminho), StandardCharsets.UTF_8).strip();
		}
		catch (IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static String regrasFixasDeAntes() {
		return arquivo("src/test/resources/ia-camadas/regras-fixas-v1.txt");
	}

	private static String regrasDoSegmentoDeAntes() {
		return arquivo("src/main/resources/nichos/estetica/regras.md");
	}

	/** Um pedido à IA (modo sombra) com o config dado; devolve o corpo que foi à Anthropic. */
	private JsonNode pedidoComConfig(Object... extras) {
		config(numA, "modo", "sombra", "ia_instrucoes", INSTRUCOES, "ia_base", BASE);
		if (extras.length > 0) {
			config(numA, extras);
		}
		return umCiclo("oi, quero ver meu pedido");
	}

	/** Um ciclo do agendador; devolve o corpo do pedido novo à Anthropic. */
	private JsonNode umCiclo(String texto) {
		int antes = PonteDasFalsas.nuvemPedidos().size();
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		cicloCom(texto);
		var pedidos = PonteDasFalsas.nuvemPedidos();
		assertThat(pedidos).hasSize(antes + 1);
		return pedidos.getLast().json();
	}

	private static String bloco(JsonNode system, int i) {
		return system.get(i).path("text").asString();
	}

	private static String blocoDoSegmento(String regras) {
		return "<regras_do_nicho>\nEstas regras valem acima das instruções da empresa que vêm a seguir: se houver conflito, vale a regra do nicho.\n\n" + regras
				+ "\n</regras_do_nicho>";
	}

	private JdbcClient naCamada() {
		return JdbcClient.create(PostgresDeTeste.compartilhado().comoDonoNaCamada());
	}

	private MvcResult previa(long numero, String token) {
		return chamar(pedido("/api/atendimento/numeros/" + numero + "/contexto", token));
	}

	// --- CAI1.1 ---

	@Test
	void cai1_1_a_carga_inicial_e_o_texto_de_antes_nas_regras_fixas_e_no_segmento() {
		assertThat(naCamada().sql("SELECT texto FROM equipe.ia_regras_fixas_versao WHERE versao = 1").query(String.class).single())
				.isEqualTo(IaNaNuvem.REGRAS).isEqualTo(regrasFixasDeAntes());
		assertThat(
				naCamada().sql("SELECT regras FROM equipe.ia_modelo_segmento_versao WHERE segmento = 'estetica' AND versao = 1").query(String.class).single())
				.isEqualTo(regrasDoSegmentoDeAntes());
	}

	@Test
	void cai1_1_sem_nicho_o_system_enviado_e_identico_ao_de_antes_byte_a_byte() {
		JsonNode system = pedidoComConfig().path("system");
		assertThat(system).hasSize(3);
		assertThat(bloco(system, 0)).isEqualTo(regrasFixasDeAntes());
		assertThat(bloco(system, 1)).isEqualTo("<instrucoes_da_empresa>\n" + INSTRUCOES + "\n</instrucoes_da_empresa>");
		assertThat(bloco(system, 2)).isEqualTo("<base_de_conhecimento>\n" + BASE + "\n</base_de_conhecimento>");
		assertThat(system.get(0).has("cache_control")).isFalse();
		assertThat(system.get(1).path("cache_control").path("type").asString()).isEqualTo("ephemeral");
		assertThat(system.get(2).path("cache_control").path("type").asString()).isEqualTo("ephemeral");
	}

	@Test
	void cai1_1_com_o_segmento_o_system_enviado_e_identico_ao_de_antes_byte_a_byte() {
		JsonNode system = pedidoComConfig("nicho", "estetica", "nicho_versao", 1).path("system");
		assertThat(system).hasSize(4);
		assertThat(bloco(system, 0)).isEqualTo(regrasFixasDeAntes());
		assertThat(bloco(system, 1)).isEqualTo(blocoDoSegmento(regrasDoSegmentoDeAntes()));
		assertThat(bloco(system, 2)).isEqualTo("<instrucoes_da_empresa>\n" + INSTRUCOES + "\n</instrucoes_da_empresa>");
		assertThat(bloco(system, 3)).isEqualTo("<base_de_conhecimento>\n" + BASE + "\n</base_de_conhecimento>");
		// a montagem estática de antes (sem banco) dá o mesmo conjunto de blocos
		var config = configs.config(numA);
		assertThat(IaNaNuvem.montarSystem(config, regrasDoSegmentoDeAntes())).isEqualTo(JSON.convertValue(system, List.class));
	}

	private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

	// --- CAI1.2 ---

	@Test
	void cai1_2_publicar_regras_fixas_vale_na_resposta_seguinte_e_a_anterior_fica_no_historico() {
		assertThat(bloco(pedidoComConfig().path("system"), 0)).isEqualTo(regrasFixasDeAntes());
		int nova = publicacao.publicarRegrasFixas("REGRA FIXA NOVA", "teste da CAI1.2", 1L);
		assertThat(nova).isEqualTo(2);
		assertThat(bloco(umCiclo("e agora?").path("system"), 0)).isEqualTo("REGRA FIXA NOVA");
		var historico = naCamada().sql("SELECT versao, motivo FROM equipe.ia_regras_fixas_versao ORDER BY versao").query().listOfRows();
		assertThat(historico).extracting(l -> ((Number) l.get("versao")).intValue()).containsExactly(1, 2);
		assertThat(naCamada().sql("SELECT texto FROM equipe.ia_regras_fixas_versao WHERE versao = 1").query(String.class).single())
				.isEqualTo(regrasFixasDeAntes());
		assertThat(historico.get(1).get("motivo")).isEqualTo("teste da CAI1.2");
	}

	@Test
	void cai1_2_publicar_o_segmento_vale_na_resposta_seguinte_para_quem_tem_o_nicho() {
		config(numA, "nicho", "estetica", "nicho_versao", 1);
		int nova = publicacao.publicarSegmento("estetica", new ModeloParaPublicar("Estética", "REGRA NOVA DO SEGMENTO", "i", "[]", "[]", "m", "{}"),
				"segmento novo", 1L);
		assertThat(nova).isEqualTo(2);
		assertThat(bloco(pedidoComConfig().path("system"), 1)).isEqualTo(blocoDoSegmento("REGRA NOVA DO SEGMENTO"));
	}

	@Test
	void cai1_2_publicacao_sem_motivo_ou_sem_texto_e_recusada_e_nada_e_gravado() {
		for (String motivo : new String[]{null, "", "   "}) {
			assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(ErroHttp.class, () -> publicacao.publicarRegrasFixas("x", motivo, 1L)).status())
					.isEqualTo(422);
		}
		assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(ErroHttp.class, () -> publicacao.publicarRegrasFixas("  ", "m", 1L)).status())
				.isEqualTo(422);
		assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(ErroHttp.class,
				() -> publicacao.publicarSegmento("Estética!", new ModeloParaPublicar("n", "r", "i", "[]", "[]", "m", "{}"), "m", 1L)).status()).isEqualTo(422);
		assertThat(naCamada().sql("SELECT count(*) FROM equipe.ia_regras_fixas_versao").query(Long.class).single()).isEqualTo(1L);
		assertThat(naCamada().sql("SELECT count(*) FROM equipe.ia_modelo_segmento_versao").query(Long.class).single()).isEqualTo(1L);
	}

	@Test
	void cai1_2_segmento_com_campo_nulo_ou_json_invalido_e_422_com_o_campo_e_nada_e_gravado() {
		var casos = Map.<String, ModeloParaPublicar>of(
				"instrucoes_obrigatorio", new ModeloParaPublicar("n", "r", null, "[]", "[]", "m", "{}"),
				"mensagem_transferencia_obrigatorio", new ModeloParaPublicar("n", "r", "i", "[]", "[]", null, "{}"),
				"base_secoes_obrigatorio", new ModeloParaPublicar("n", "r", "i", null, "[]", "m", "{}"),
				"base_secoes_invalido", new ModeloParaPublicar("n", "r", "i", "{nao e json", "[]", "m", "{}"),
				"retomadas_invalido", new ModeloParaPublicar("n", "r", "i", "[]", "{}", "m", "{}"),
				"ajustes_obrigatorio", new ModeloParaPublicar("n", "r", "i", "[]", "[]", "m", null),
				"ajustes_invalido", new ModeloParaPublicar("n", "r", "i", "[]", "[]", "m", "[]"));
		casos.forEach((campo, modelo) -> {
			var erro = org.assertj.core.api.Assertions.catchThrowableOfType(ErroHttp.class, () -> publicacao.publicarSegmento("estetica", modelo, "m", 1L));
			assertThat(erro.status()).as(campo).isEqualTo(422);
			assertThat(erro.getMessage()).isEqualTo(campo);
		});
		assertThat(naCamada().sql("SELECT count(*) FROM equipe.ia_modelo_segmento_versao").query(Long.class).single()).isEqualTo(1L);
	}

	// --- CAI1.3 ---

	@Test
	void cai1_3_cada_pedido_registra_as_versoes_de_regras_fixas_e_do_segmento() {
		publicacao.publicarRegrasFixas("REGRA FIXA 2", "para a versão 2", 1L);
		publicacao.publicarSegmento("estetica", new ModeloParaPublicar("Estética", "REGRA DO SEGMENTO 2", "i", "[]", "[]", "m", "{}"), "v2 do segmento", 1L);
		pedidoComConfig("nicho", "estetica", "nicho_versao", 1);
		Map<String, Object> uso = usos().getLast();
		assertThat(((Number) uso.get("ia_regras_versao")).intValue()).isEqualTo(2);
		assertThat(uso.get("ia_segmento")).isEqualTo("estetica");
		assertThat(((Number) uso.get("ia_segmento_versao")).intValue()).isEqualTo(2);
	}

	@Test
	void cai1_3_sem_segmento_registra_so_as_regras_fixas() {
		pedidoComConfig();
		Map<String, Object> uso = usos().getLast();
		assertThat(((Number) uso.get("ia_regras_versao")).intValue()).isEqualTo(1);
		assertThat(uso.get("ia_segmento")).isNull();
		assertThat(uso.get("ia_segmento_versao")).isNull();
	}

	// --- a ligação dos números que já têm nicho ---

	@Test
	void um_numero_que_ja_tinha_o_nicho_estetica_na_versao_1_segue_com_o_mesmo_texto_e_o_numero_sem_nicho_nao_ganha_segmento() {
		var sem = pedidoComConfig().path("system");
		assertThat(sem).hasSize(3);
		config(numA, "nicho", "estetica", "nicho_versao", 1);
		var com = umCiclo("outra mensagem").path("system");
		assertThat(com).hasSize(4);
		assertThat(bloco(com, 1)).isEqualTo(blocoDoSegmento(regrasDoSegmentoDeAntes()));
		assertThat(com.get(0)).isEqualTo(sem.get(0));
		assertThat(com.get(2)).isEqualTo(sem.get(1));
		assertThat(com.get(3)).isEqualTo(sem.get(2));
	}

	// --- a prévia da equipe ---

	@Test
	void a_previa_da_equipe_e_o_que_a_ia_recebe_com_as_versoes() {
		config(numA, "modo", "sombra", "ia_instrucoes", INSTRUCOES, "ia_base", BASE, "nicho", "estetica", "nicho_versao", 1);
		var r = previa(numA, tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		JsonNode corpo = corpo(r);
		assertThat(corpo.path("numero_id").asLong()).isEqualTo(numA);
		assertThat(corpo.path("regras_fixas_versao").asInt()).isEqualTo(1);
		assertThat(corpo.path("segmento").asString()).isEqualTo("estetica");
		assertThat(corpo.path("segmento_versao").asInt()).isEqualTo(1);
		JsonNode enviado = umCiclo("oi, quero ver meu pedido").path("system");
		assertThat(corpo.path("system")).isEqualTo(enviado);
	}

	@Test
	void a_previa_sem_segmento_devolve_so_tres_blocos_e_segmento_nulo_e_acompanha_a_publicacao() {
		config(numA, "ia_instrucoes", INSTRUCOES, "ia_base", BASE);
		publicacao.publicarRegrasFixas("REGRA FIXA 2", "para a prévia", 1L);
		JsonNode corpo = corpo(previa(numA, tokenDoDono()));
		assertThat(corpo.path("regras_fixas_versao").asInt()).isEqualTo(2);
		assertThat(corpo.path("segmento").isNull()).isTrue();
		assertThat(corpo.path("segmento_versao").isNull()).isTrue();
		assertThat(corpo.path("system")).hasSize(3);
		assertThat(bloco(corpo.path("system"), 0)).isEqualTo("REGRA FIXA 2");
	}

	@Test
	void a_previa_exige_sessao_a_funcao_e_a_equipe_e_o_numero_existe() {
		assertThat(status(previa(numA, null))).isEqualTo(401);
		long cliente = criarUsuario("so-leitura", Map.of("atendimento_config", "ver"));
		assertThat(status(previa(numA, tokenDoUsuario(cliente)))).as("a clínica não vê o contexto montado").isEqualTo(403);
		long semFuncao = criarUsuario("so-logs", Map.of("logs", "ver"));
		assertThat(status(previa(numA, tokenDoUsuario(semFuncao)))).isEqualTo(403);
		assertThat(status(previa(999999, tokenDoDono()))).isEqualTo(404);
		assertThat(status(chamar(pedido("/api/atendimento/numeros/abc/contexto", tokenDoDono())))).isEqualTo(422);
	}
}
