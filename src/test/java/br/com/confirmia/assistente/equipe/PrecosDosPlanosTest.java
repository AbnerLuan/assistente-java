package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec A, D15, CAA.30 e CAA.31: o preço versionado do plano, ajustável sem deploy, e a escolha caso a caso do que acontece com as assinaturas existentes (novas, todas em X dias, todas
 * agora), com as condições por cliente por cima. Os valores são de TESTE. Relógio fixo em 20/11/2026.
 */
class PrecosDosPlanosTest extends BaseDaCobranca {

	private static final long NOVO = 35_000;

	private String preco(String codigo, Object... campos) {
		return json(campos);
	}

	private org.springframework.test.web.servlet.MvcResult versao(String periodicidade, long valor, String aplicacao, Integer dias, String desde) {
		var corpo = new java.util.LinkedHashMap<String, Object>();
		corpo.put("periodicidade", periodicidade);
		corpo.put("valor_centavos", valor);
		corpo.put("aplicacao", aplicacao);
		if (dias != null) {
			corpo.put("dias_para_existentes", dias);
		}
		if (desde != null) {
			corpo.put("vigente_desde", desde);
		}
		corpo.put("motivo", "reajuste de teste");
		return naEquipe("POST", "/api/equipe/planos/estetica-essencial/precos",
				json(corpo.entrySet().stream().flatMap(e -> java.util.stream.Stream.of(e.getKey(), e.getValue())).toArray()));
	}

	private long precoVigente(long assinatura) {
		return escalarNaCamada(Long.class, "SELECT p.valor_centavos FROM equipe.assinatura a JOIN equipe.preco_do_plano p ON p.id = a.preco_id WHERE a.id = ?",
				assinatura);
	}

	@Test
	void caa30_a_versao_nova_para_amanha_vale_so_amanha_e_a_lista_mostra_as_duas_com_motivo_e_autor() {
		var antes = clienteComConta("Clínica Antes", "antes@exemplo.com.br");
		var r = versao("mensal", NOVO, "novas", null, "2026-11-21");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("assinaturas_afetadas").asInt()).isZero();
		long hoje = assinar(antes.clienteId(), "2026-12-30");
		assertThat(precoVigente(hoje)).as("hoje, a versão antiga").isEqualTo(MENSAL);

		hoje(2026, 11, 21);
		var depois = clienteComConta("Clínica Depois", "depois@exemplo.com.br");
		long amanha = assinar(depois.clienteId(), "2026-12-30");
		assertThat(precoVigente(amanha)).as("amanhã, a nova").isEqualTo(NOVO);
		assertThat(precoVigente(hoje)).as("a existente fica na que contratou").isEqualTo(MENSAL);

		var planos = corpo(obter("/api/equipe/planos", tokenDaEquipe()));
		var estetica = planos.get(0);
		assertThat(estetica.get("codigo").asString()).isEqualTo("estetica-essencial");
		assertThat(estetica.get("vigentes").get("mensal").asLong()).isEqualTo(NOVO);
		var mensais = estetica.get("precos").valueStream().filter(p -> p.get("periodicidade").asString().equals("mensal")).toList();
		assertThat(mensais).hasSize(2);
		assertThat(mensais.getFirst().get("motivo").asString()).isEqualTo("reajuste de teste");
		assertThat(mensais.getFirst().get("criado_por").asString()).isEqualTo("Administrador");
	}

	@Test
	void caa30_data_no_passado_valor_invalido_e_mesma_data_dao_422_e_409() {
		assertThat(status(versao("mensal", NOVO, "novas", null, "2026-11-19"))).isEqualTo(422);
		assertThat(status(versao("mensal", 0, "novas", null, null))).isEqualTo(422);
		assertThat(status(versao("mensal", -5, "novas", null, null))).isEqualTo(422);
		assertThat(status(versao("mensal", NOVO, "novas", null, "2026-12-01"))).isEqualTo(201);
		assertThat(status(versao("mensal", NOVO + 1, "novas", null, "2026-12-01"))).as("mesma data").isEqualTo(409);
		assertThat(status(versao("mensal", NOVO, "tudo", null, null))).isEqualTo(422);
		assertThat(status(versao("mensal", NOVO, "todas_em_dias", null, null))).as("sem X").isEqualTo(422);
		assertThat(status(versao("mensal", NOVO, "todas_em_dias", 0, null))).isEqualTo(422);
		assertThat(status(versao("mensal", NOVO, "todas_em_dias", 366, null))).isEqualTo(422);
		assertThat(status(versao("mensal", NOVO, "novas", 10, null))).as("X só vale em todas_em_dias").isEqualTo(422);
		assertThat(status(naEquipe("POST", "/api/equipe/planos/nao-existe/precos",
				json("periodicidade", "mensal", "valor_centavos", NOVO, "aplicacao", "novas", "motivo", "abc")))).isEqualTo(404);
	}

	@Test
	void caa30_desligar_o_plano_recusa_assinatura_nova_sem_tocar_nas_existentes_e_plano_novo_nasce_inativo() {
		var a = clienteComConta("Clínica A", "a@exemplo.com.br");
		long existente = assinar(a.clienteId(), "2026-12-30");
		var r = naEquipe("PATCH", "/api/equipe/planos/estetica-essencial", json("ativo", false, "motivo", "pausa nas vendas"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var b = clienteComConta("Clínica B", "b@exemplo.com.br");
		var recusada = naEquipe("POST", "/api/equipe/clientes/" + b.clienteId() + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", "2026-12-30"));
		assertThat(status(recusada)).isEqualTo(422);
		assertThat(estadoDaAssinatura(existente)).isEqualTo("teste");

		var nova = naEquipe("POST", "/api/equipe/planos",
				json("codigo", "plano-novo", "nome", "Plano novo", "precos", Map.of("mensal", 10_000, "anual", 100_000), "motivo", "teste"));
		assertThat(status(nova)).as(texto(nova)).isEqualTo(201);
		assertThat(status(naEquipe("POST", "/api/equipe/planos",
				json("codigo", "plano-novo", "nome", "Repetido", "precos", Map.of("mensal", 1, "anual", 1), "motivo", "teste"))))
				.isEqualTo(409);
		var emPlanoNovo = naEquipe("POST", "/api/equipe/clientes/" + b.clienteId() + "/assinatura",
				json("plano", "plano-novo", "periodicidade", "mensal", "teste_ate", "2026-12-30"));
		assertThat(status(emPlanoNovo)).as("o plano novo nasce inativo").isEqualTo(422);
		assertThat(status(naEquipe("PATCH", "/api/equipe/planos/plano-novo", json("ativo", true, "motivo", "pode vender")))).isEqualTo(200);
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + b.clienteId() + "/assinatura",
				json("plano", "plano-novo", "periodicidade", "mensal", "teste_ate", "2026-12-30")))).isEqualTo(201);
		assertThat(status(naEquipe("PATCH", "/api/equipe/planos/nao-existe", json("ativo", true, "motivo", "abc")))).isEqualTo(404);
		assertThat(status(naEquipe("PATCH", "/api/equipe/planos/plano-novo", json("motivo", "sem campo")))).isEqualTo(422);
	}

	/** As quatro assinaturas do CAA.31: especial até o mês que vem, desconto de 10%, sem condição, e um anual pago. */
	private long[] quatro() {
		var especial = clienteComConta("Especial", "especial@exemplo.com.br");
		var desconto = clienteComConta("Desconto", "desconto@exemplo.com.br");
		var comum = clienteComConta("Comum", "comum@exemplo.com.br");
		var anual = clienteComConta("Anual", "anual@exemplo.com.br");
		long a = assinar(especial.clienteId(), "2026-12-30");
		long b = assinar(desconto.clienteId(), "2026-12-30");
		long c = assinar(comum.clienteId(), "2026-12-30");
		var r = naEquipe("POST", "/api/equipe/clientes/" + anual.clienteId() + "/assinatura",
				json("plano", "estetica-essencial", "periodicidade", "anual", "teste_ate", "2026-12-30"));
		long d = corpo(r).get("assinatura_id").asLong();
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + anual.clienteId() + "/pagamentos/manual",
				json("valor_centavos", ANUAL, "vencimento", "2026-12-30", "pago_em", "2026-11-20", "motivo", "Pix direto")))).isEqualTo(201);
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + especial.clienteId() + "/assinatura/condicoes",
				json("tipo", "preco_especial", "valor", 20_000, "fim", "2026-12-31", "motivo", "acordo de lançamento")))).isEqualTo(201);
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + desconto.clienteId() + "/assinatura/condicoes",
				json("tipo", "desconto_percentual", "valor", 1_000, "motivo", "parceria")))).isEqualTo(201);
		return new long[]{a, b, c, d};
	}

	private Long reajuste(long assinatura) {
		return escalarNaCamada(Long.class, "SELECT coalesce((SELECT reajuste_em - date '2026-11-20' FROM equipe.assinatura WHERE id = ?), -1)", assinatura);
	}

	@Test
	void caa31_novas_nao_muda_nenhuma_existente_so_a_assinatura_criada_depois_nasce_na_nova() {
		long[] ids = quatro();
		var r = versao("mensal", NOVO, "novas", null, null);
		assertThat(status(r)).isEqualTo(201);
		assertThat(corpo(r).get("assinaturas_afetadas").asInt()).isZero();
		assertThat(corpo(r).get("existentes_a_partir_de").isNull()).isTrue();
		for (long id : ids) {
			assertThat(reajuste(id)).isEqualTo(-1);
		}
		assertThat(precoVigente(ids[2])).isEqualTo(MENSAL);
		var nova = clienteComConta("Nova", "nova@exemplo.com.br");
		assertThat(precoVigente(assinar(nova.clienteId(), "2026-12-30"))).isEqualTo(NOVO);
		assertThat(escalarNaCamada(String.class, "SELECT aplicacao FROM equipe.preco_do_plano WHERE valor_centavos = ?", NOVO)).isEqualTo("novas");
	}

	@Test
	void caa31_todas_em_30_dias_marca_o_reajuste_avisa_o_responsavel_e_so_a_regua_do_dia_efetiva() {
		long[] ids = quatro();
		carteiro.zerar();
		var r = versao("mensal", NOVO, "todas_em_dias", 30, null);
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("assinaturas_afetadas").asInt()).as("as três mensais; o anual não").isEqualTo(3);
		assertThat(corpo(r).get("existentes_a_partir_de").asString()).isEqualTo("2026-12-20");
		assertThat(reajuste(ids[0])).isEqualTo(30);
		assertThat(reajuste(ids[1])).isEqualTo(30);
		assertThat(reajuste(ids[2])).isEqualTo(30);
		assertThat(reajuste(ids[3])).as("o anual pago não muda").isEqualTo(-1);
		assertThat(carteiro.enviados()).as("um e-mail por responsável, só dos três").filteredOn(e -> e.assunto().contains("novo valor")).hasSize(3);
		assertThat(precoVigente(ids[2])).as("hoje o preço é o da versão que contratou").isEqualTo(MENSAL);
		assertThat(escalarNaCamada(Integer.class, "SELECT dias_para_existentes FROM equipe.preco_do_plano WHERE valor_centavos = ?", NOVO)).isEqualTo(30);

		// o responsável vê "novo valor a partir de" com o valor já com as condições dele
		var responsavel = clienteDe("desconto@exemplo.com.br");
		var cobranca = corpo(obter("/api/conta/cobranca", tokenDoResponsavel(responsavel)));
		assertThat(cobranca.get("reajuste_em").asString()).isEqualTo("2026-12-20");
		assertThat(cobranca.get("reajuste_valor_centavos").asLong()).as("10% sobre o preço novo").isEqualTo(31_500);
		var especial = corpo(obter("/api/conta/cobranca", tokenDoResponsavel(clienteDe("especial@exemplo.com.br"))));
		assertThat(especial.get("reajuste_valor_centavos").asLong()).as("o preço especial segue até o fim dele").isEqualTo(20_000);

		hoje(2026, 12, 19);
		voltaDaRegua();
		assertThat(precoVigente(ids[2])).as("ainda não").isEqualTo(MENSAL);
		hoje(2026, 12, 20);
		voltaDaRegua();
		assertThat(precoVigente(ids[2])).isEqualTo(NOVO);
		assertThat(reajuste(ids[2])).isEqualTo(-1);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura WHERE acao = 'reajuste'")).isEqualTo(3);
		// depois do fim do especial (31/12), o preço novo vale para ele
		hoje(2027, 1, 5);
		var ficha = corpo(obter("/api/equipe/clientes/" + clienteDe("especial@exemplo.com.br").clienteId() + "/cobranca", tokenDaEquipe()));
		assertThat(ficha.get("assinatura").get("valor_hoje_centavos").asLong()).isEqualTo(NOVO);
	}

	@Test
	void caa31_todas_agora_ja_cobra_o_preco_novo_no_proximo_vencimento() {
		long[] ids = quatro();
		var r = versao("mensal", NOVO, "todas_agora", null, null);
		assertThat(status(r)).isEqualTo(201);
		assertThat(corpo(r).get("existentes_a_partir_de").asString()).isEqualTo("2026-11-20");
		voltaDaRegua();
		assertThat(precoVigente(ids[2])).isEqualTo(NOVO);
		assertThat(precoVigente(ids[1])).isEqualTo(NOVO);
		var ficha = corpo(obter("/api/equipe/clientes/" + clienteDe("desconto@exemplo.com.br").clienteId() + "/cobranca", tokenDaEquipe()));
		assertThat(ficha.get("assinatura").get("valor_proximo_vencimento_centavos").asLong()).isEqualTo(31_500);
		assertThat(precoVigente(ids[3])).as("o anual não é do preço mensal").isEqualTo(ANUAL);
	}

	@ParameterizedTest
	@ValueSource(strings = {"todas_em_dias", "todas_agora"})
	void caa31_uma_segunda_versao_todas_substitui_o_reajuste_pendente_e_uma_novas_nao(String primeira) {
		long[] ids = quatro();
		assertThat(status(versao("mensal", NOVO, primeira, "todas_em_dias".equals(primeira) ? 30 : null, "2026-11-21"))).isEqualTo(201);
		long primeiro = escalarNaCamada(Long.class, "SELECT reajuste_preco_id FROM equipe.assinatura WHERE id = ?", ids[2]);
		assertThat(status(versao("mensal", NOVO + 1_000, "novas", null, "2026-11-22"))).isEqualTo(201);
		assertThat(escalarNaCamada(Long.class, "SELECT reajuste_preco_id FROM equipe.assinatura WHERE id = ?", ids[2])).as("novas não toca no pendente")
				.isEqualTo(primeiro);
		assertThat(status(versao("mensal", NOVO + 2_000, "todas_em_dias", 10, "2026-11-23"))).isEqualTo(201);
		assertThat(escalarNaCamada(Long.class, "SELECT reajuste_preco_id FROM equipe.assinatura WHERE id = ?", ids[2])).as("vale a última escolha")
				.isNotEqualTo(primeiro);
		assertThat(escalarNaCamada(Long.class,
				"SELECT valor_centavos FROM equipe.preco_do_plano WHERE id = (SELECT reajuste_preco_id FROM equipe.assinatura WHERE id = ?)", ids[2]))
				.isEqualTo(NOVO + 2_000);
	}

	@Test
	void a_lista_de_assinaturas_do_plano_mostra_a_versao_o_reajuste_e_se_e_a_vigente() {
		long[] ids = quatro();
		assertThat(status(versao("mensal", NOVO, "todas_em_dias", 30, null))).isEqualTo(201);
		var lista = corpo(obter("/api/equipe/planos/estetica-essencial/assinaturas", tokenDaEquipe()));
		assertThat(lista).hasSize(4);
		var comum = lista.valueStream().filter(l -> l.get("assinatura_id").asLong() == ids[2]).findFirst().orElseThrow();
		assertThat(comum.get("valor_centavos").asLong()).isEqualTo(MENSAL);
		assertThat(comum.get("reajuste_em").asString()).isEqualTo("2026-12-20");
		assertThat(comum.get("versao_vigente").asBoolean()).as("a versão dela já não é a vigente").isFalse();
		assertThat(status(obter("/api/equipe/planos/nao-existe/assinaturas", tokenDaEquipe()))).isEqualTo(404);
		List<String> semUso = List.of(preco("x"));
		assertThat(semUso).hasSize(1);
	}

	@Test
	void caa29_uma_semente_alterada_so_por_sql_muda_o_preco_que_as_rotas_devolvem_sem_reiniciar() {
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("vigentes").get("mensal").asLong()).isEqualTo(MENSAL);
		naCamada(j -> j.sql("UPDATE equipe.preco_do_plano SET valor_centavos = 1234500 WHERE plano_id = 1 AND periodicidade = 'mensal'").update());
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("vigentes").get("mensal").asLong()).isEqualTo(1_234_500);
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-12-30");
		assertThat(corpo(obter("/api/equipe/clientes/" + c.clienteId() + "/cobranca", tokenDaEquipe())).get("assinatura").get("valor_hoje_centavos").asLong())
				.isEqualTo(1_234_500);
		assertThat(id).isPositive();
	}

	// --- ajudas ---

	private final java.util.Map<String, ClienteCriado> porEmail = new java.util.HashMap<>();

	@Override
	protected ClienteCriado criarCliente(String nome, String email) {
		var c = super.criarCliente(nome, email);
		porEmail.put(email, c);
		return c;
	}

	private ClienteCriado clienteDe(String email) {
		return porEmail.get(email);
	}

	private String tokenDoResponsavel(ClienteCriado c) {
		liberarDaTrocaDeSenha(c);
		return tokenDoUsuarioNoCliente(c.usuarioId());
	}

	@Test
	void o7_o_preco_do_numero_de_whatsapp_adicional_so_fica_cadastrado_no_plano() {
		var planos = corpo(obter("/api/equipe/planos", tokenDaEquipe()));
		assertThat(planos.get(0).has("preco_numero_adicional_centavos")).isTrue();
		assertThat(planos.get(0).get("preco_numero_adicional_centavos").isNull()).as("sem preço até a equipe cadastrar").isTrue();
		var r = naEquipe("PATCH", "/api/equipe/planos/estetica-essencial", json("preco_numero_adicional_centavos", 9700, "motivo", "combinado com o cliente"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("preco_numero_adicional_centavos").asLong()).isEqualTo(9700);
		// o resto do plano não muda (nome e ativo seguem), e nada é cobrado por isso: as assinaturas e os preços ficam como estavam
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("ativo").asBoolean()).isTrue();
		// nulo apaga o preço; negativo é recusado
		assertThat(status(naEquipe("PATCH", "/api/equipe/planos/estetica-essencial", json("preco_numero_adicional_centavos", null, "motivo", "tirei o preco"))))
				.isEqualTo(200);
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("preco_numero_adicional_centavos").isNull()).isTrue();
		assertThat(status(naEquipe("PATCH", "/api/equipe/planos/estetica-essencial", json("preco_numero_adicional_centavos", -1, "motivo", "valor invalido"))))
				.isEqualTo(422);
	}
	/** CAX16.7 (spec X lote 4): o anual parcelado no cartão fica cadastrado ao lado do à vista; o total é parcelas x parcela; nada é cobrado por ele. */
	@Test
	void cax16_7_o_anual_no_cartao_so_fica_cadastrado_ao_lado_do_a_vista() {
		var planos = corpo(obter("/api/equipe/planos", tokenDaEquipe()));
		assertThat(planos.get(0).has("anual_no_cartao")).isTrue();
		assertThat(planos.get(0).get("anual_no_cartao").isNull()).as("sem anual no cartão até a equipe cadastrar").isTrue();
		var antes = planos.get(0).get("vigentes").get("anual").asLong();

		var r = naEquipe("PATCH", "/api/equipe/planos/estetica-essencial",
				json("anual_no_cartao", java.util.Map.of("parcelas", 12, "parcela_centavos", 23700), "motivo", "combinado"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var depois = corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0);
		assertThat(depois.get("anual_no_cartao").get("parcelas").asInt()).isEqualTo(12);
		assertThat(depois.get("anual_no_cartao").get("parcela_centavos").asLong()).isEqualTo(23700);
		assertThat(depois.get("anual_no_cartao").get("total_centavos").asLong()).as("12 x 237,00").isEqualTo(284400);
		// o à vista, o nome, o ativo e o preço do número adicional não mudam, e nenhuma assinatura é tocada
		assertThat(depois.get("vigentes").get("anual").asLong()).isEqualTo(antes);
		assertThat(depois.get("ativo").asBoolean()).isTrue();
		assertThat(depois.get("preco_numero_adicional_centavos").isNull()).isTrue();
		// o outro plano segue sem
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(1).get("anual_no_cartao").isNull()).isTrue();

		// mexer só no preço do número adicional não apaga o anual no cartão
		assertThat(status(naEquipe("PATCH", "/api/equipe/planos/estetica-essencial", json("preco_numero_adicional_centavos", 9700, "motivo", "outro campo"))))
				.isEqualTo(200);
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("anual_no_cartao").get("parcelas").asInt()).isEqualTo(12);

		// nulo apaga as duas colunas
		assertThat(status(naEquipe("PATCH", "/api/equipe/planos/estetica-essencial", json("anual_no_cartao", null, "motivo", "tirei do cartão"))))
				.isEqualTo(200);
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("anual_no_cartao").isNull()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"parcelas\":1,\"parcela_centavos\":100}", "{\"parcelas\":25,\"parcela_centavos\":100}",
			"{\"parcelas\":12,\"parcela_centavos\":0}",
			"{\"parcelas\":12}", "{\"parcela_centavos\":100}", "{\"parcelas\":\"doze\",\"parcela_centavos\":100}",
			"{\"parcelas\":12,\"parcela_centavos\":100,\"juros\":1}", "[]", "5"})
	void cax16_7_anual_no_cartao_invalido_da_422_e_nao_grava(String anual) {
		var r = naEquipe("PATCH", "/api/equipe/planos/estetica-essencial", "{\"anual_no_cartao\":" + anual + ",\"motivo\":\"teste de validação\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("anual_no_cartao").isNull()).isTrue();
	}

	@Test
	void cax16_7_sem_nenhum_campo_o_patch_continua_recusado() {
		assertThat(status(naEquipe("PATCH", "/api/equipe/planos/estetica-essencial", json("motivo", "nada para mudar")))).isEqualTo(422);
	}

	/** CAX16.7: sem motivo o PATCH do anual no cartão dá 422 e não grava (com valor ou com nulo). */
	@Test
	void cax16_7_patch_do_anual_sem_motivo_da_422_e_nao_grava() {
		var r = naEquipe("PATCH", "/api/equipe/planos/estetica-essencial",
				json("anual_no_cartao", java.util.Map.of("parcelas", 12, "parcela_centavos", 23700)));
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("anual_no_cartao").isNull()).isTrue();
	}

	/** D1 do QA: a parcela tem teto (R$ 100.000,00) e o total nunca estoura nem fica negativo. */
	@Test
	void cax16_7_parcela_acima_do_teto_da_422_e_no_teto_o_total_e_exato() {
		var acima = naEquipe("PATCH", "/api/equipe/planos/estetica-essencial",
				json("anual_no_cartao", java.util.Map.of("parcelas", 24, "parcela_centavos", ModelosDaCobranca.PARCELA_MAXIMA_CENTAVOS + 1), "motivo",
						"acima do teto"));
		assertThat(status(acima)).as(texto(acima)).isEqualTo(422);
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("anual_no_cartao").isNull()).isTrue();
		var noTeto = naEquipe("PATCH", "/api/equipe/planos/estetica-essencial",
				json("anual_no_cartao", java.util.Map.of("parcelas", 24, "parcela_centavos", ModelosDaCobranca.PARCELA_MAXIMA_CENTAVOS), "motivo", "no teto"));
		assertThat(status(noTeto)).as(texto(noTeto)).isEqualTo(200);
		assertThat(corpo(obter("/api/equipe/planos", tokenDaEquipe())).get(0).get("anual_no_cartao").get("total_centavos").asLong()).isEqualTo(240_000_000L);
	}

	/** Item do revisor: a mudança do anual deixa uma linha na auditoria da equipe com o motivo, quem mudou e o valor de antes e de depois. */
	@Test
	void cax16_7_o_anual_no_cartao_grava_auditoria_com_motivo_quem_antes_e_depois() {
		var plano = "/api/equipe/planos/estetica-essencial";
		assertThat(status(naEquipe("PATCH", plano,
				json("anual_no_cartao", java.util.Map.of("parcelas", 12, "parcela_centavos", 23700), "motivo", "combinado com o comercial"))))
				.isEqualTo(200);
		assertThat(
				status(naEquipe("PATCH", plano, json("anual_no_cartao", java.util.Map.of("parcelas", 10, "parcela_centavos", 27000), "motivo", "novo acordo"))))
				.isEqualTo(200);
		assertThat(status(naEquipe("PATCH", plano, json("anual_no_cartao", null, "motivo", "tirei do cartão")))).isEqualTo(200);
		// mexer em outro campo não registra a linha do anual
		assertThat(status(naEquipe("PATCH", plano, json("preco_numero_adicional_centavos", 9700, "motivo", "outro campo")))).isEqualTo(200);
		var linhas = linhasNoCliente(1L,
				"SELECT login, metodo, status, alvo::text AS alvo FROM painel_auditoria WHERE rota = '/api/equipe/planos/{codigo}#anual_no_cartao' ORDER BY id");
		assertThat(linhas).hasSize(3);
		assertThat(linhas.get(0)).containsEntry("login", "equipe:dono").containsEntry("metodo", "PATCH");
		assertThat((String) linhas.get(0).get("alvo")).contains("\"motivo\": \"combinado com o comercial\"", "\"alterado_por\": \"dono\"",
				"\"anual_no_cartao_antes\": null", "\"anual_no_cartao_depois\": {\"parcelas\": 12, \"parcela_centavos\": 23700}", "estetica-essencial");
		assertThat((String) linhas.get(1).get("alvo")).contains("\"anual_no_cartao_antes\": {\"parcelas\": 12, \"parcela_centavos\": 23700}",
				"\"anual_no_cartao_depois\": {\"parcelas\": 10, \"parcela_centavos\": 27000}");
		assertThat((String) linhas.get(2).get("alvo")).contains("\"anual_no_cartao_antes\": {\"parcelas\": 10, \"parcela_centavos\": 27000}",
				"\"anual_no_cartao_depois\": null");
	}
}
