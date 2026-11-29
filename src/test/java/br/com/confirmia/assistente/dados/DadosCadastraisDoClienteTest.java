package br.com.confirmia.assistente.dados;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;
import br.com.confirmia.assistente.base.teste.CepFalso;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec D, D1, as rotas do cliente: CAD1.1, CAD1.2, CAD1.4 a CAD1.8, CAD1.11 a CAD1.13, mais o responsável, o usuário comum e o "ver como". Tudo sintético; o Asaas e o ViaCEP são falsos
 * no loopback.
 */
@ExtendWith(OutputCaptureExtension.class)
class DadosCadastraisDoClienteTest extends BaseDaCobranca {

	static final CepFalso CEP = new CepFalso();
	private static final String ROTA = "/api/conta/dados-cadastrais";
	private static final String CPF = "52998224725";
	private static final String CNPJ = "11222333000181";
	private static final String HASH = "scrypt$16384$8$1$AQIDBAUGBwgJCgsMDQ4PEA==$YhHCjuDqrsFWqvK5aBStudLELmXFQGmaTuEiEhOXfpA=";

	@DynamicPropertySource
	static void cep(DynamicPropertyRegistry registro) {
		registro.add("assistente.cep.url", CEP::urlBase);
	}

	@BeforeEach
	void zerarOCep() {
		CEP.reiniciar();
	}

	private String responsavel(ClienteCriado c) {
		liberarDaTrocaDeSenha(c);
		return tokenDoUsuarioNoCliente(c.usuarioId());
	}

	private long versoes(long cliente) {
		return escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.dados_cadastrais WHERE cliente_id = ?", cliente);
	}

	private Map<String, Object> versao(long cliente, int versao) {
		return linhasNaCamada("SELECT * FROM equipe.dados_cadastrais WHERE cliente_id = ? AND versao = ?", cliente, versao).getFirst();
	}

	private ClienteCriado clienteSemConta(String nome, String email) {
		return criarCliente(nome, email);
	}

	@Test
	void cad1_1_salvar_o_telefone_cria_a_versao_seguinte_e_a_leitura_devolve_a_vigente() {
		var c = clienteSemConta("Clínica A", "a@exemplo.com.br");
		String t = responsavel(c);
		var vazio = obter(ROTA, t);
		assertThat(status(vazio)).as(texto(vazio)).isEqualTo(200);
		assertThat(corpo(vazio).get("versao").isNull()).as("nunca salvou").isTrue();
		assertThat(corpo(vazio).get("completo").asBoolean()).isFalse();
		for (String tel : List.of("11911110001", "11911110002")) {
			assertThat(status(enviar("PUT", ROTA, t, json("responsavel_telefone", tel)))).isEqualTo(200);
		}
		assertThat(status(enviar("PUT", ROTA, t, json("cidade", "Cidade de Teste")))).isEqualTo(200);
		assertThat(versoes(c.clienteId())).isEqualTo(3);
		var r = enviar("PUT", ROTA, t, json("responsavel_telefone", "(11) 91111-0004"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("versao").asInt()).isEqualTo(4);
		assertThat(versoes(c.clienteId())).isEqualTo(4);
		assertThat(versao(c.clienteId(), 3)).containsEntry("responsavel_telefone", "11911110002").containsEntry("cidade", "Cidade de Teste");
		assertThat(versao(c.clienteId(), 4)).containsEntry("responsavel_telefone", "11911110004").containsEntry("cidade", "Cidade de Teste")
				.containsEntry("alterado_por_tipo", "cliente").containsEntry("origem", "painel").containsEntry("alterado_por_id", c.usuarioId());
		var lida = corpo(obter(ROTA, t));
		assertThat(lida.get("versao").asInt()).isEqualTo(4);
		assertThat(lida.get("dados").get("responsavel_telefone").asString()).isEqualTo("11911110004");
		assertThat(lida.get("somente_leitura").asBoolean()).isFalse();
		assertThat(lida.has("historico")).as("o cliente não vê o histórico").isFalse();
	}

	@Test
	void cad1_2_salvar_o_mesmo_conteudo_nao_cria_versao() {
		var c = clienteSemConta("Clínica A", "a@exemplo.com.br");
		String t = responsavel(c);
		assertThat(status(enviar("PUT", ROTA, t, json("responsavel_telefone", "11911110001", "cidade", "X")))).isEqualTo(200);
		assertThat(status(enviar("PUT", ROTA, t, json("responsavel_telefone", "11911110001", "cidade", "X")))).isEqualTo(200);
		assertThat(status(enviar("PUT", ROTA, t, json("cidade", "X")))).isEqualTo(200);
		assertThat(status(enviar("PUT", ROTA, t, "{}"))).isEqualTo(200);
		assertThat(versoes(c.clienteId())).isEqualTo(1);
	}

	@Test
	void cad1_4_um_cliente_nunca_le_nem_grava_o_de_outro_e_o_historico_e_so_da_equipe() {
		var a = clienteSemConta("Clínica A", "a@exemplo.com.br");
		var b = clienteSemConta("Clínica B", "b@exemplo.com.br");
		String ta = responsavel(a);
		String tb = responsavel(b);
		assertThat(status(enviar("PUT", ROTA, ta, json("cidade", "Cidade-Sentinela-de-A", "nome_do_negocio", "Negócio-Sentinela-de-A")))).isEqualTo(200);
		var doB = obter(ROTA, tb);
		assertThat(status(doB)).isEqualTo(200);
		assertThat(texto(doB)).doesNotContain("Sentinela-de-A");
		assertThat(corpo(doB).get("versao").isNull()).isTrue();
		assertThat(status(enviar("PUT", ROTA, tb, json("cidade", "Só-de-B")))).isEqualTo(200);
		assertThat(escalarNaCamada(String.class, "SELECT cidade FROM equipe.dados_cadastrais WHERE cliente_id = ? AND versao = 1", a.clienteId()))
				.isEqualTo("Cidade-Sentinela-de-A");
		assertThat(status(enviar("PUT", ROTA, ta, json("cidade", "Cidade-nova-de-A")))).isEqualTo(200);
		assertThat(texto(obter(ROTA, ta))).doesNotContain("historico").doesNotContain("Cidade-Sentinela-de-A");
		// a equipe, não o cliente, tem a rota do histórico
		var rota = enviar("GET", "/api/equipe/clientes/" + a.clienteId() + "/dados-cadastrais", ta, (String) null);
		assertThat(status(rota)).isEqualTo(403);
		assertThat(texto(rota)).contains("master");
	}

	@Test
	void cad1_5_documento_com_digito_errado_ou_incoerente_telefone_e_cep_curtos_sao_422_com_o_campo_e_nada_e_gravado() {
		var c = clienteSemConta("Clínica A", "a@exemplo.com.br");
		String t = responsavel(c);
		for (String[] caso : new String[][]{{"documento", "52998224726"}, {"documento", "11111111111"}, {"responsavel_telefone", "1191111"}, {"cep", "0100100"},
				{"uf", "ZZ"}, {"email_fiscal", "sem-arroba"}, {"responsavel_cpf", "123"}}) {
			var r = enviar("PUT", ROTA, t, json(caso[0], caso[1], "cidade", "Cidade que não pode entrar"));
			assertThat(status(r)).as(caso[0] + ": " + texto(r)).isEqualTo(422);
			assertThat(corpo(r).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"" + caso[0] + "\"]");
		}
		var incoerente = enviar("PUT", ROTA, t, json("tipo_pessoa", "fisica", "documento", CNPJ));
		assertThat(status(incoerente)).isEqualTo(422);
		assertThat(corpo(incoerente).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"documento\"]");
		assertThat(status(enviar("PUT", ROTA, t, json("campo_inventado", "x")))).isEqualTo(422);
		assertThat(versoes(c.clienteId())).as("nada foi gravado").isZero();
	}

	@Test
	void cad1_6_salvar_so_o_telefone_funciona_e_a_resposta_lista_o_que_falta() {
		var c = clienteSemConta("Clínica A", "a@exemplo.com.br");
		var r = enviar("PUT", ROTA, responsavel(c), json("responsavel_telefone", "11911110001"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var corpo = corpo(r);
		assertThat(corpo.get("completo").asBoolean()).isFalse();
		var faltando = corpo.get("faltando").valueStream().map(n -> n.asString()).toList();
		assertThat(faltando).contains("tipo_pessoa", "nome_legal", "documento", "cep", "numero", "email_fiscal").doesNotContain("responsavel_telefone",
				"complemento");
		assertThat(faltando).hasSize(14);
		assertThat(corpo.get("pode_trocar_documento").asBoolean()).isTrue();
	}

	@Test
	void ficha_completa_marca_completo_e_pessoa_fisica_nao_guarda_o_cpf_do_responsavel() {
		var c = clienteSemConta("Clínica A", "a@exemplo.com.br");
		var r = enviar("PUT", ROTA, responsavel(c),
				json("tipo_pessoa", "fisica", "nome_do_negocio", "Negócio", "nome_legal", "Fulana de Tal", "documento", CPF, "responsavel_nome",
						"Fulana de Tal",
						"responsavel_papel", "dono", "responsavel_telefone", "11911110001", "responsavel_email", "f@exemplo.com.br", "responsavel_cpf", CPF,
						"cep", "01001000",
						"logradouro", "Praça Sintética", "numero", "10", "bairro", "Centro", "cidade", "Cidade", "uf", "sp", "email_fiscal",
						"nota@exemplo.com.br"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("completo").asBoolean()).isTrue();
		assertThat(corpo(r).get("faltando")).isEmpty();
		assertThat(corpo(r).get("dados").get("responsavel_cpf").isNull()).isTrue();
		assertThat(corpo(r).get("dados").get("uf").asString()).isEqualTo("SP");
	}

	@Test
	void cad1_7_com_pagamento_confirmado_o_cliente_nao_troca_documento_nem_tipo_mas_a_equipe_troca() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		String t = responsavel(c);
		assertThat(status(enviar("PUT", ROTA, t, json("tipo_pessoa", "fisica", "documento", CPF)))).isEqualTo(200);
		// antes do pagamento o cliente troca sozinho
		assertThat(status(enviar("PUT", ROTA, t, json("tipo_pessoa", "juridica", "documento", CNPJ)))).isEqualTo(200);
		assertThat(corpo(obter(ROTA, t)).get("pode_trocar_documento").asBoolean()).isTrue();
		long assinatura = assinar(c.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, pago_em, criado_em) "
				+ "VALUES (?, ?, 100, 'pix', 'pago', date '2026-11-20', now(), now())").params(assinatura, c.clienteId()).update());
		long antes = versoes(c.clienteId());
		var documento = enviar("PUT", ROTA, t, json("documento", CPF, "tipo_pessoa", "fisica"));
		assertThat(status(documento)).isEqualTo(409);
		assertThat(detalhe(documento)).isEqualTo("documento_bloqueado");
		assertThat(status(enviar("PUT", ROTA, t, json("tipo_pessoa", "fisica")))).as("trocar só o tipo deixa o documento incoerente").isEqualTo(422);
		assertThat(status(enviar("PUT", ROTA, t, json("documento", null)))).as("apagar também é trocar").isEqualTo(409);
		assertThat(versoes(c.clienteId())).as("nada foi gravado").isEqualTo(antes);
		assertThat(corpo(obter(ROTA, t)).get("pode_trocar_documento").asBoolean()).isFalse();
		// o resto o cliente altera sempre, e repetir o mesmo documento não é troca
		assertThat(status(enviar("PUT", ROTA, t, json("documento", CNPJ, "responsavel_telefone", "11911110001")))).isEqualTo(200);
		// a equipe pode
		var daEquipe = naEquipe("PUT", "/api/equipe/clientes/" + c.clienteId() + "/dados-cadastrais", json("tipo_pessoa", "fisica", "documento", CPF));
		assertThat(status(daEquipe)).as(texto(daEquipe)).isEqualTo(200);
		var ultima = linhasNaCamada("SELECT * FROM equipe.dados_cadastrais WHERE cliente_id = ? ORDER BY versao DESC LIMIT 1", c.clienteId()).getFirst();
		assertThat(ultima).containsEntry("documento", CPF).containsEntry("alterado_por_tipo", "equipe").containsEntry("alterado_por_id", 1L)
				.containsEntry("origem", "equipe");
	}

	@Test
	void cad1_8_a_versao_nova_copia_razao_social_documento_e_email_para_a_conta() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		var r = enviar("PUT", ROTA, responsavel(c),
				json("nome_legal", "Razão Nova Ltda", "documento", CNPJ, "tipo_pessoa", "juridica", "email_fiscal", "nota@exemplo.com.br"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var conta = linhasNaCamada("SELECT razao_social, documento, email_cobranca FROM equipe.conta WHERE cliente_id = ?", c.clienteId()).getFirst();
		assertThat(conta).containsEntry("razao_social", "Razão Nova Ltda").containsEntry("documento", CNPJ).containsEntry("email_cobranca",
				"nota@exemplo.com.br");
		// salvar só o telefone não mexe na conta
		assertThat(status(enviar("PUT", ROTA, responsavel(c), json("responsavel_telefone", "11911110001")))).isEqualTo(200);
		assertThat(escalarNaCamada(String.class, "SELECT razao_social FROM equipe.conta WHERE cliente_id = ?", c.clienteId())).isEqualTo("Razão Nova Ltda");
	}

	@Test
	void usuario_comum_ve_so_o_nome_do_negocio_e_nao_salva_e_o_ver_como_so_le() {
		var c = clienteSemConta("Clínica A", "a@exemplo.com.br");
		String t = responsavel(c);
		assertThat(status(enviar("PUT", ROTA, t, json("nome_do_negocio", "Negócio de A", "documento", CPF, "tipo_pessoa", "fisica")))).isEqualTo(200);
		PostgresDeTeste.compartilhado().semearComoDono(c.clienteId(),
				"INSERT INTO painel_usuario (tenant_id, login, nome, senha_hash, ativo, trocar_senha, criado_em, atualizado_em) VALUES (" + c.clienteId()
						+ ", 'recepcao@exemplo.com.br', 'Recepção', '" + HASH + "', TRUE, FALSE, '2026-01-01', '2026-01-01')");
		long outro = escalarNoCliente(c.clienteId(), Long.class, "SELECT id FROM painel_usuario WHERE login = 'recepcao@exemplo.com.br'");
		String tOutro = tokenDoUsuarioNoCliente(outro);
		var lida = obter(ROTA, tOutro);
		assertThat(status(lida)).isEqualTo(200);
		assertThat(corpo(lida).get("dados").propertyNames()).containsExactly("nome_do_negocio");
		assertThat(corpo(lida).get("somente_leitura").asBoolean()).isTrue();
		assertThat(corpo(lida).has("completo")).isFalse();
		assertThat(texto(lida)).doesNotContain(CPF);
		var salvar = enviar("PUT", ROTA, tOutro, json("cidade", "X"));
		assertThat(status(salvar)).isEqualTo(403);
		assertThat(detalhe(salvar)).isEqualTo("responsavel");
		// ver como: a equipe vê tudo, não grava
		var acesso = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/acesso", json("modo", "editar", "motivo", "conferir os dados do cliente"));
		assertThat(status(acesso)).as(texto(acesso)).isEqualTo(201);
		String tAcesso = corpo(acesso).get("token").asString();
		var vista = obter(ROTA, tAcesso);
		assertThat(status(vista)).as(texto(vista)).isEqualTo(200);
		assertThat(corpo(vista).get("somente_leitura").asBoolean()).isTrue();
		var tentativa = enviar("PUT", ROTA, tAcesso, json("cidade", "Y"));
		assertThat(status(tentativa)).isEqualTo(403);
		assertThat(versoes(c.clienteId())).isEqualTo(1);
		assertThat(status(obter(ROTA, null))).isEqualTo(401);
	}

	@Test
	void cad1_11_a_busca_de_cep_devolve_achado_nao_encontrado_e_indisponivel_sem_5xx() {
		var c = clienteSemConta("Clínica A", "a@exemplo.com.br");
		String t = responsavel(c);
		var achado = obter("/api/conta/cep/01001-000", t);
		assertThat(status(achado)).as(texto(achado)).isEqualTo(200);
		assertThat(corpo(achado).get("estado").asString()).isEqualTo("achado");
		assertThat(corpo(achado).get("logradouro").asString()).isEqualTo("Praça Sintética");
		assertThat(corpo(achado).get("bairro").asString()).isEqualTo("Centro Teste");
		assertThat(corpo(achado).get("cidade").asString()).isEqualTo("Cidade de Teste");
		assertThat(corpo(achado).get("uf").asString()).isEqualTo("SP");
		assertThat(corpo(achado).get("codigo_ibge").asString()).isEqualTo("3550308");
		assertThat(CEP.pedidos()).containsExactly("/01001000/json/");
		var inexistente = obter("/api/conta/cep/99999999", t);
		assertThat(status(inexistente)).isEqualTo(200);
		assertThat(texto(inexistente)).isEqualTo("{\"estado\":\"nao_encontrado\"}");
		CEP.responderSempreCom(500, "{}");
		assertThat(texto(obter("/api/conta/cep/01001000", t))).isEqualTo("{\"estado\":\"indisponivel\"}");
		CEP.responderSempreCom(200, "isto não é json");
		assertThat(texto(obter("/api/conta/cep/01001000", t))).isEqualTo("{\"estado\":\"indisponivel\"}");
		CEP.responderSempreCom(0, "");
		CEP.demorar(4_500);
		long inicio = System.nanoTime();
		var lento = obter("/api/conta/cep/01001000", t);
		long ms = (System.nanoTime() - inicio) / 1_000_000;
		assertThat(status(lento)).isEqualTo(200);
		assertThat(texto(lento)).isEqualTo("{\"estado\":\"indisponivel\"}");
		assertThat(ms).as("o tempo limite é de 3 s, sem repetição").isBetween(2_500L, 4_400L);
		assertThat(CEP.pedidos()).hasSize(5);
		// conexão lenta que pinga: cada leitura chega a tempo, mas o limite de 3 s vale para o pedido TODO
		CEP.reiniciar();
		CEP.gotejar(true);
		inicio = System.nanoTime();
		var pingando = obter("/api/conta/cep/01001000", t);
		ms = (System.nanoTime() - inicio) / 1_000_000;
		assertThat(texto(pingando)).isEqualTo("{\"estado\":\"indisponivel\"}");
		assertThat(ms).as("limite total de 3 s").isBetween(2_500L, 4_400L);
		assertThat(status(obter("/api/conta/cep/123", t))).as("CEP fora do formato").isEqualTo(422);
		assertThat(status(obter("/api/conta/cep/01001000", null))).isEqualTo(401);
	}

	@Test
	void cad1_12_o_asaas_recebe_o_endereco_na_criacao_e_a_atualizacao_a_cada_versao_e_a_falha_nao_desfaz_a_versao() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		String t = responsavel(c);
		assertThat(status(
				enviar("PUT", ROTA, t, json("responsavel_telefone", "11911110001", "cep", "01001000", "numero", "10", "complemento", "sala 2", "nome_legal",
						"Razão da A Ltda", "documento", CNPJ, "tipo_pessoa", "juridica", "email_fiscal", "nota@exemplo.com.br"))))
				.isEqualTo(200);
		assertThat(ASAAS.pedidos()).as("ainda não está no Asaas").isEmpty();
		assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		var criado = ASAAS.pedidos("POST", "/customers").getFirst().json();
		assertThat(criado.get("name").asString()).isEqualTo("Razão da A Ltda");
		assertThat(criado.get("cpfCnpj").asString()).isEqualTo(CNPJ);
		assertThat(criado.get("email").asString()).isEqualTo("nota@exemplo.com.br");
		assertThat(criado.get("mobilePhone").asString()).isEqualTo("11911110001");
		assertThat(criado.get("postalCode").asString()).isEqualTo("01001000");
		assertThat(criado.get("addressNumber").asString()).isEqualTo("10");
		assertThat(criado.get("addressComplement").asString()).isEqualTo("sala 2");
		String idNoAsaas = ASAAS.idDoCliente();
		// versão nova de cliente ligado: atualiza no Asaas (POST /customers/{id})
		assertThat(status(enviar("PUT", ROTA, t, json("responsavel_telefone", "11911110002")))).isEqualTo(200);
		esperar("a atualização no Asaas", () -> ASAAS.pedidos("POST", "/customers/").size() == 1);
		assertThat(ASAAS.pedidos("POST", "/customers/").getFirst().caminho()).isEqualTo("/customers/" + idNoAsaas);
		assertThat(ASAAS.cliente(idNoAsaas)).containsEntry("mobilePhone", "11911110002");
		// sem mudança: nenhuma chamada nova
		assertThat(status(enviar("PUT", ROTA, t, json("responsavel_telefone", "11911110002")))).isEqualTo(200);
		// falha do Asaas: a versão fica, a pendência é marcada, a equipe repete
		ASAAS.falharAsProximas("POST /customers", 1);
		long antes = versoes(c.clienteId());
		var r = enviar("PUT", ROTA, t, json("responsavel_telefone", "11911110003"));
		assertThat(status(r)).as("a falha do Asaas não chega ao cliente").isEqualTo(200);
		assertThat(versoes(c.clienteId())).isEqualTo(antes + 1);
		esperar("a pendência", () -> Boolean.TRUE
				.equals(escalarNaCamada(Boolean.class, "SELECT dados_no_asaas_pendente FROM equipe.conta WHERE cliente_id = ?", c.clienteId())));
		var ficha = corpo(naEquipe("GET", "/api/equipe/clientes/" + c.clienteId() + "/dados-cadastrais", null));
		assertThat(ficha.get("asaas").get("ligado").asBoolean()).isTrue();
		assertThat(ficha.get("asaas").get("pendente").asBoolean()).isTrue();
		var repetir = naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/dados-cadastrais/asaas", null);
		assertThat(status(repetir)).as(texto(repetir)).isEqualTo(200);
		assertThat(ASAAS.cliente(idNoAsaas)).containsEntry("mobilePhone", "11911110003");
		assertThat(escalarNaCamada(Boolean.class, "SELECT dados_no_asaas_pendente FROM equipe.conta WHERE cliente_id = ?", c.clienteId())).isFalse();
	}

	@Test
	void duas_versoes_seguidas_o_asaas_fica_com_a_ultima_mesmo_com_o_asaas_lento() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		String t = responsavel(c);
		assertThat(status(enviar("PUT", ROTA, t, json("responsavel_telefone", "11911110001")))).isEqualTo(200);
		assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		String idNoAsaas = ASAAS.idDoCliente();
		ASAAS.demorarTudo(300);
		for (String tel : List.of("11911110002", "11911110003", "11911110004")) {
			assertThat(status(enviar("PUT", ROTA, t, json("responsavel_telefone", tel)))).isEqualTo(200);
		}
		esperar("os envios", () -> ASAAS.pedidos("POST", "/customers/").size() >= 1
				&& "11911110004".equals(String.valueOf(ASAAS.cliente(idNoAsaas).get("mobilePhone"))));
		// dá tempo de uma thread atrasada atropelar, se houvesse ordem trocada
		try {
			Thread.sleep(1_500);
		}
		catch (InterruptedException interrompido) {
			Thread.currentThread().interrupt();
		}
		assertThat(ASAAS.cliente(idNoAsaas)).containsEntry("mobilePhone", "11911110004");
		var corpos = ASAAS.pedidos("POST", "/customers/").stream().map(p -> p.json().get("mobilePhone").asString()).toList();
		assertThat(corpos).isSorted().last().isEqualTo("11911110004");
		assertThat(escalarNaCamada(Boolean.class, "SELECT dados_no_asaas_pendente FROM equipe.conta WHERE cliente_id = ?", c.clienteId())).isFalse();
	}

	@Test
	void cad1_7_a_trava_olha_tambem_a_conta_se_a_equipe_apagou_o_documento_da_ficha_o_cliente_nao_o_troca() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		String t = responsavel(c);
		assertThat(status(enviar("PUT", ROTA, t, json("tipo_pessoa", "juridica", "documento", CNPJ)))).isEqualTo(200);
		long assinatura = assinar(c.clienteId(), "2026-12-05");
		naCamada(j -> j.sql("INSERT INTO equipe.pagamento (assinatura_id, cliente_id, valor_centavos, forma, estado, vencimento, pago_em, criado_em) "
				+ "VALUES (?, ?, 100, 'pix', 'pago', date '2026-11-20', now(), now())").params(assinatura, c.clienteId()).update());
		var apagou = naEquipe("PUT", "/api/equipe/clientes/" + c.clienteId() + "/dados-cadastrais", json("tipo_pessoa", null, "documento", null));
		assertThat(status(apagou)).as(texto(apagou)).isEqualTo(200);
		assertThat(corpo(obter(ROTA, t)).get("dados").get("documento").isNull()).isTrue();
		assertThat(escalarNaCamada(String.class, "SELECT documento FROM equipe.conta WHERE cliente_id = ?", c.clienteId())).as("a conta guarda o que vale")
				.isEqualTo(CNPJ);
		long antes = versoes(c.clienteId());
		var outro = enviar("PUT", ROTA, t, json("tipo_pessoa", "fisica", "documento", CPF));
		assertThat(status(outro)).as(texto(outro)).isEqualTo(409);
		assertThat(detalhe(outro)).isEqualTo("documento_bloqueado");
		assertThat(status(enviar("PUT", ROTA, t, json("documento", CPF)))).as("documento diferente do da conta").isEqualTo(409);
		assertThat(versoes(c.clienteId())).isEqualTo(antes);
		assertThat(status(enviar("PUT", ROTA, t, json("responsavel_telefone", "11911110001")))).as("o resto segue livre").isEqualTo(200);
		assertThat(status(enviar("PUT", ROTA, t, json("tipo_pessoa", "juridica", "documento", CNPJ)))).as("repor o mesmo documento da conta não é troca")
				.isEqualTo(200);
	}

	@Test
	void cad1_13_nenhum_log_nem_auditoria_traz_cpf_cnpj_telefone_ou_endereco(CapturedOutput saida) {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		String t = responsavel(c);
		assinar(c.clienteId(), "2026-12-05");
		assertThat(status(naEquipe("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", json("forma", "cartao")))).isEqualTo(200);
		ASAAS.falharAsProximas("POST /customers", 1);
		var r = enviar("PUT", ROTA, t,
				json("tipo_pessoa", "fisica", "documento", CPF, "responsavel_telefone", "11955550123", "cep", "01001000", "logradouro", "Rua-Sentinela-Xyz",
						"numero", "7771",
						"bairro", "Bairro-Sentinela-Xyz", "cidade", "Cidade-Sentinela-Xyz", "nome_legal", "Nome-Legal-Sentinela"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		esperar("a pendência", () -> Boolean.TRUE
				.equals(escalarNaCamada(Boolean.class, "SELECT dados_no_asaas_pendente FROM equipe.conta WHERE cliente_id = ?", c.clienteId())));
		// também as falhas de validação e a equipe
		enviar("PUT", ROTA, t, json("documento", "52998224726"));
		naEquipe("PUT", "/api/equipe/clientes/" + c.clienteId() + "/dados-cadastrais",
				json("responsavel_telefone", "11955550999", "logradouro", "Rua-Sentinela-Equipe"));
		obter("/api/conta/cep/01001000", t);
		String log = saida.getAll();
		for (String sentinela : List.of(CPF, "11955550123", "11955550999", "01001000", "Rua-Sentinela", "Bairro-Sentinela", "Cidade-Sentinela", "7771",
				"Nome-Legal-Sentinela", CNPJ)) {
			assertThat(log).as("o log não pode trazer " + sentinela).doesNotContain(sentinela);
		}
		var auditoria = linhasNoCliente(c.clienteId(), "SELECT rota, metodo, alvo::text AS alvo, login FROM painel_auditoria").toString();
		assertThat(auditoria).contains("/api/conta/dados-cadastrais");
		for (String sentinela : List.of(CPF, "11955550123", "01001000", "Rua-Sentinela", "Bairro-Sentinela", "Cidade-Sentinela", "7771",
				"Nome-Legal-Sentinela")) {
			assertThat(auditoria).as("a auditoria não pode trazer " + sentinela).doesNotContain(sentinela);
		}
		assertThat(log).as("o log leva só ids e nomes de campo").contains("Dados cadastrais do cliente " + c.clienteId() + ": versão");
	}
}
