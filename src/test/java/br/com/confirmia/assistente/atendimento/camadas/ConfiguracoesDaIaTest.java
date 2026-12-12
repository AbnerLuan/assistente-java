package br.com.confirmia.assistente.atendimento.camadas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.atendimento.IaNaNuvem;
import br.com.confirmia.assistente.base.teste.BaseDaConta;
import tools.jackson.databind.JsonNode;

/**
 * Spec I2, integração com o PostgreSQL de teste: Configurações › IA da equipe. CAI2.1 (só o administrador publica), CAI2.2 (motivo obrigatório e "voltar para a versão N"
 * cria a N+1), CAI2.3 (texto entre colchetes pede confirmação), mais rascunho, prévia, histórico, uso do segmento e ajustes padrão. O banco volta à carga da V34 a cada teste.
 */
@org.springframework.test.context.TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")
@Timeout(300)
class ConfiguracoesDaIaTest extends BaseDaConta {

	@org.springframework.beans.factory.annotation.Autowired
	private br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas publicacao;

	private static final String REGRAS = "/api/equipe/ia/regras-fixas";
	private static final String ESTETICA = "/api/equipe/ia/segmentos/estetica";
	private static final String AJUSTES = "/api/equipe/ia/ajustes-padrao";
	private static final String SEGMENTO_AJUSTES = "ajustes_padrao";

	/** O token de um membro de papel {@code equipe} (não administrador), criado na camada. */
	private String tokenDoMembroComum() {
		long id = escalarNaCamada(Long.class, "INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) "
				+ "VALUES ('ana.i2', 'Ana', 'x', 'equipe', now(), now()) RETURNING id");
		long agora = relogio.instant().getEpochSecond();
		return assinar(CABECALHO, "{\"sub\":\"e:" + id + "\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
	}

	private MvcResult admin(String metodo, String url, Object... corpo) {
		return enviar(metodo, url, tokenDaEquipe(), corpo.length == 0 ? null : json(corpo));
	}

	private JsonNode ok(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private static Map<String, Object> modelo(String regras) {
		return new java.util.LinkedHashMap<>(
				Map.of("nome", "Estética", "regras", regras, "instrucoes", "Instruções novas", "mensagem_transferencia", "Já te retorno.",
						"base_secoes", List.of(Map.of("chave", "servicos", "titulo", "Serviços e preços", "texto", "Limpeza de pele")), "retomadas",
						List.of(Map.of("apos_dias", 1, "texto", "Oi! Posso ajudar?")), "ajustes", Map.of()));
	}

	private MvcResult publicarModelo(Map<String, Object> corpo, String motivo, Boolean confirmar) {
		var c = new java.util.LinkedHashMap<>(corpo);
		c.put("motivo", motivo);
		if (confirmar != null) {
			c.put("confirmar_texto_pendente", confirmar);
		}
		return enviar("POST", ESTETICA + "/publicar", tokenDaEquipe(), JSON.writeValueAsString(c));
	}

	// --- CAI2.1 ---

	@Test
	void cai2_1_membro_sem_o_papel_ve_mas_nao_grava_nem_publica() {
		String comum = tokenDoMembroComum();
		var le = obter(REGRAS, comum);
		assertThat(status(le)).as(texto(le)).isEqualTo(200);
		assertThat(corpo(le).path("pode_publicar").asBoolean()).isFalse();
		assertThat(corpo(le).path("publicada").path("versao").asInt()).isEqualTo(1);
		assertThat(status(obter(ESTETICA, comum))).isEqualTo(200);
		assertThat(status(obter(AJUSTES, comum))).isEqualTo(200);
		assertThat(status(obter("/api/equipe/ia/segmentos", comum))).isEqualTo(200);
		assertThat(status(obter(REGRAS + "/versoes", comum))).isEqualTo(200);
		assertThat(status(obter(REGRAS + "/versoes/1", comum))).isEqualTo(200);
		String corpoDeTexto = json("texto", "X", "motivo", "tentativa");
		for (String[] chamada : new String[][]{{"PUT", REGRAS + "/rascunho"}, {"POST", REGRAS + "/publicar"}, {"POST", REGRAS + "/versoes/1/voltar"},
				{"PUT", ESTETICA + "/rascunho"}, {"POST", ESTETICA + "/publicar"}, {"POST", ESTETICA + "/versoes/1/voltar"}, {"PUT", AJUSTES}}) {
			var r = enviar(chamada[0], chamada[1], comum, corpoDeTexto);
			assertThat(status(r)).as(chamada[0] + " " + chamada[1]).isEqualTo(403);
			assertThat(detalhe(r)).isEqualTo("administrador");
		}
		assertThat(status(enviar("DELETE", REGRAS + "/rascunho", comum, (String) null))).isEqualTo(403);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).isEqualTo(1L);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_rascunho")).isZero();
	}

	@Test
	void cai2_1_usuario_do_cliente_recebe_403_master_e_sem_token_401() {
		var c = criarCliente("Empresa Ativa", "ativa-i2@exemplo.com.br");
		liberarDaTrocaDeSenha(c);
		String doUsuario = tokenDoUsuarioNoCliente(c.usuarioId());
		assertThat(detalhe(obter(REGRAS, doUsuario))).isEqualTo("master");
		assertThat(status(enviar("POST", REGRAS + "/publicar", doUsuario, json("texto", "X", "motivo", "abc")))).isEqualTo(403);
		assertThat(status(obter(REGRAS, null))).isEqualTo(401);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).isEqualTo(1L);
	}

	// --- CAI2.2 ---

	@Test
	void cai2_2_publicar_exige_motivo_e_nada_e_gravado_sem_ele() {
		for (String motivo : new String[]{"", "  ", "ab"}) {
			var r = admin("POST", REGRAS + "/publicar", "texto", "REGRA NOVA", "motivo", motivo);
			assertThat(status(r)).as(motivo).isEqualTo(422);
		}
		assertThat(status(admin("POST", REGRAS + "/publicar", "texto", "REGRA NOVA"))).isEqualTo(422);
		assertThat(status(admin("POST", REGRAS + "/publicar", "texto", "  ", "motivo", "abc"))).isEqualTo(422);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).isEqualTo(1L);
	}

	@Test
	void cai2_2_publicar_e_voltar_para_a_versao_2_cria_a_versao_3_com_o_texto_da_2() {
		assertThat(ok(admin("POST", REGRAS + "/publicar", "texto", "REGRA DA VERSAO 2", "motivo", "segunda versão")).path("versao").asInt()).isEqualTo(2);
		assertThat(ok(admin("POST", REGRAS + "/publicar", "texto", "REGRA DA VERSAO 3", "motivo", "terceira versão")).path("versao").asInt()).isEqualTo(3);
		var volta = ok(admin("POST", REGRAS + "/versoes/2/voltar", "motivo", "a 3 piorou"));
		assertThat(volta.path("versao").asInt()).isEqualTo(4);
		var atual = ok(obter(REGRAS, tokenDaEquipe()));
		assertThat(atual.path("publicada").path("versao").asInt()).isEqualTo(4);
		assertThat(atual.path("publicada").path("texto").asString()).isEqualTo("REGRA DA VERSAO 2");
		assertThat(atual.path("publicada").path("motivo").asString()).isEqualTo("a 3 piorou");
		var historico = ok(obter(REGRAS + "/versoes", tokenDaEquipe()));
		assertThat(historico).hasSize(4);
		assertThat(historico.get(0).path("versao").asInt()).isEqualTo(4);
		assertThat(historico.get(0).has("texto")).as("a lista não leva o texto").isFalse();
		assertThat(ok(obter(REGRAS + "/versoes/1", tokenDaEquipe())).path("texto").asString()).isEqualTo(IaNaNuvem.REGRAS);
		assertThat(ok(obter(REGRAS + "/versoes/3", tokenDaEquipe())).path("texto").asString()).isEqualTo("REGRA DA VERSAO 3");
		assertThat(status(obter(REGRAS + "/versoes/99", tokenDaEquipe()))).isEqualTo(404);
		assertThat(status(obter(REGRAS + "/versoes/abc", tokenDaEquipe()))).isEqualTo(422);
		assertThat(status(admin("POST", REGRAS + "/versoes/99/voltar", "motivo", "abc"))).isEqualTo(404);
		assertThat(status(admin("POST", REGRAS + "/versoes/1/voltar"))).isEqualTo(422);
	}

	@Test
	void rascunho_das_regras_salva_le_e_some_ao_publicar_e_a_previa_usa_o_texto_da_tela() {
		var salvo = ok(admin("PUT", REGRAS + "/rascunho", "texto", "RASCUNHO EM ANDAMENTO", "base_versao", 1));
		assertThat(salvo.path("rascunho").path("texto").asString()).isEqualTo("RASCUNHO EM ANDAMENTO");
		assertThat(salvo.path("rascunho").path("base_versao").asInt()).isEqualTo(1);
		assertThat(ok(obter(REGRAS, tokenDaEquipe())).path("publicada").path("versao").asInt()).as("o rascunho não vale para a IA").isEqualTo(1);
		var previa = ok(admin("POST", REGRAS + "/previa", "texto", "TEXTO DA PRÉVIA"));
		assertThat(previa.path("system")).hasSize(3);
		assertThat(previa.path("system").get(0).path("text").asString()).isEqualTo("TEXTO DA PRÉVIA");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).as("a prévia não grava").isEqualTo(1L);
		assertThat(status(admin("POST", REGRAS + "/previa"))).isEqualTo(422);
		ok(admin("POST", REGRAS + "/publicar", "texto", "RASCUNHO EM ANDAMENTO", "motivo", "do rascunho", "base_versao", 1));
		assertThat(ok(obter(REGRAS, tokenDaEquipe())).path("rascunho").isNull()).isTrue();
		var descartado = admin("PUT", REGRAS + "/rascunho", "texto", "OUTRO");
		assertThat(status(descartado)).isEqualTo(200);
		assertThat(status(enviar("DELETE", REGRAS + "/rascunho", tokenDaEquipe(), (String) null))).isEqualTo(204);
		assertThat(ok(obter(REGRAS, tokenDaEquipe())).path("rascunho").isNull()).isTrue();
	}

	@Test
	void publicar_a_partir_de_um_rascunho_velho_da_409_versao_mudou() {
		ok(admin("POST", REGRAS + "/publicar", "texto", "OUTRA PESSOA PUBLICOU", "motivo", "antes"));
		var r = admin("POST", REGRAS + "/publicar", "texto", "MINHA", "motivo", "depois", "base_versao", 1);
		assertThat(status(r)).isEqualTo(409);
		assertThat(detalhe(r)).isEqualTo("versao_mudou");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).isEqualTo(2L);
	}

	@Test
	void duas_publicacoes_sobre_a_mesma_base_a_segunda_recebe_409_e_nao_cria_versao() {
		assertThat(publicacao.publicarRegrasFixas("PRIMEIRA", "base 1", 1L, 1)).isEqualTo(2);
		var erro = org.assertj.core.api.Assertions.catchThrowableOfType(br.com.confirmia.assistente.base.erro.ErroHttp.class,
				() -> publicacao.publicarRegrasFixas("SEGUNDA", "também base 1", 1L, 1));
		assertThat(erro.status()).isEqualTo(409);
		assertThat(erro).hasMessage("versao_mudou");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).isEqualTo(2L);
		var modelo = new br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas.ModeloParaPublicar("Estética", "r", "i", "[]", "[]", "m", "{}");
		assertThat(publicacao.publicarSegmento("estetica", modelo, "base 1", 1L, 1)).isEqualTo(2);
		var erroDoModelo = org.assertj.core.api.Assertions.catchThrowableOfType(br.com.confirmia.assistente.base.erro.ErroHttp.class,
				() -> publicacao.publicarSegmento("estetica", modelo, "base 1 de novo", 1L, 1));
		assertThat(erroDoModelo.status()).isEqualTo(409);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_modelo_segmento_versao WHERE segmento = 'estetica'")).isEqualTo(2L);
	}

	@Test
	void sessao_de_acesso_a_um_cliente_recebe_403_master_nas_rotas_de_configuracao() {
		var c = criarCliente("Empresa Acesso", "acesso-i2@exemplo.com.br");
		var acesso = enviar("POST", "/api/equipe/clientes/" + c.clienteId() + "/acesso", tokenDaEquipe(), json("modo", "editar", "motivo", "suporte do teste"));
		assertThat(status(acesso)).as(texto(acesso)).isEqualTo(201);
		String doAcesso = corpo(acesso).get("token").asString();
		for (String url : new String[]{REGRAS, REGRAS + "/versoes", "/api/equipe/ia/segmentos", ESTETICA, AJUSTES}) {
			var r = obter(url, doAcesso);
			assertThat(status(r)).as(url).isEqualTo(403);
			assertThat(detalhe(r)).isEqualTo("master");
		}
		var grava = enviar("POST", REGRAS + "/publicar", doAcesso, json("texto", "X", "motivo", "tentativa"));
		assertThat(status(grava)).isEqualTo(403);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).isEqualTo(1L);
	}

	// --- modelos de segmento e CAI2.3 ---

	@Test
	void a_lista_de_segmentos_traz_estetica_sem_a_linha_dos_ajustes_e_quantos_clientes_usam() {
		noCliente(1, j -> {
			j.sql("INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (801, 'i2-a', 'A', true, true, 'conectado', now())")
					.update();
			j.sql("INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (802, 'i2-b', 'B', false, true, 'conectado', now())")
					.update();
			j.sql("INSERT INTO atendimento_config (numero_id, atualizado_em, mensagem_transferencia, nicho, nicho_versao) VALUES (801, now(), 'm', 'estetica', 1), "
					+ "(802, now(), 'm', 'estetica', 1)").update();
			return null;
		});
		ok(admin("PUT", AJUSTES, "ajustes", Map.of("agrupamento_s", 10), "motivo", "ajuste de teste"));
		var lista = ok(obter("/api/equipe/ia/segmentos", tokenDaEquipe()));
		assertThat(lista).hasSize(1);
		assertThat(lista.get(0).path("segmento").asString()).isEqualTo("estetica");
		assertThat(lista.get(0).path("nome").asString()).isEqualTo("Estética");
		assertThat(lista.get(0).path("versao").asInt()).isEqualTo(1);
		assertThat(lista.get(0).path("clientes").asInt()).isEqualTo(1);
		assertThat(lista.get(0).path("numeros").asInt()).isEqualTo(2);
		var um = ok(obter(ESTETICA, tokenDaEquipe()));
		assertThat(um.path("uso").path("numeros").asInt()).isEqualTo(2);
		assertThat(um.path("publicada").path("regras").asString()).isNotBlank();
		assertThat(um.path("publicada").path("base_secoes").isArray()).isTrue();
		assertThat(status(obter("/api/equipe/ia/segmentos/ajustes_padrao", tokenDaEquipe()))).as("a chave reservada não é segmento").isEqualTo(422);
		assertThat(status(obter("/api/equipe/ia/segmentos/nao_existe", tokenDaEquipe()))).isEqualTo(404);
		assertThat(status(obter("/api/equipe/ia/segmentos/Maiuscula", tokenDaEquipe()))).isEqualTo(422);
	}

	@Test
	void cai2_3_modelo_com_trecho_entre_colchetes_pede_confirmacao_e_sem_colchetes_publica_direto() {
		var pendente = publicarModelo(modelo("Regra do segmento [A JU ESCREVE]"), "primeira", null);
		assertThat(status(pendente)).isEqualTo(409);
		assertThat(detalhe(pendente)).isEqualTo("texto_pendente");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_modelo_segmento_versao WHERE segmento = 'estetica'")).isEqualTo(1L);
		assertThat(status(publicarModelo(modelo("Regra do segmento [A JU ESCREVE]"), "primeira", false))).isEqualTo(409);
		assertThat(ok(publicarModelo(modelo("Regra do segmento [A JU ESCREVE]"), "confirmado", true)).path("versao").asInt()).isEqualTo(2);
		assertThat(ok(publicarModelo(modelo("Regra limpa"), "sem pendência", null)).path("versao").asInt()).isEqualTo(3);
		var atual = ok(obter(ESTETICA, tokenDaEquipe())).path("publicada");
		assertThat(atual.path("versao").asInt()).isEqualTo(3);
		assertThat(atual.path("regras").asString()).isEqualTo("Regra limpa");
		assertThat(atual.path("base_secoes").get(0).path("titulo").asString()).isEqualTo("Serviços e preços");
		assertThat(atual.path("retomadas").get(0).path("apos_dias").asInt()).isEqualTo(1);
	}

	@Test
	void modelo_invalido_da_422_e_voltar_o_segmento_publica_a_versao_nova_igual_a_escolhida() {
		var semNome = modelo("r");
		semNome.remove("nome");
		assertThat(status(publicarModelo(semNome, "abc", null))).isEqualTo(422);
		var tentativaMa = modelo("r");
		tentativaMa.put("retomadas", List.of(Map.of("apos_dias", 0, "texto", "x")));
		assertThat(status(publicarModelo(tentativaMa, "abc", null))).isEqualTo(422);
		var ajusteMau = modelo("r");
		ajusteMau.put("ajustes", Map.of("max_turnos_ia", 1));
		assertThat(status(publicarModelo(ajusteMau, "abc", null))).isEqualTo(422);
		var secaoMa = modelo("r");
		secaoMa.put("base_secoes", List.of(Map.of("chave", "Maiúscula", "titulo", "t", "texto", "x")));
		assertThat(status(publicarModelo(secaoMa, "abc", null))).isEqualTo(422);
		assertThat(status(publicarModelo(modelo("r"), "", null))).isEqualTo(422);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_modelo_segmento_versao")).isEqualTo(1L);

		ok(publicarModelo(modelo("Regra da versão 2"), "versão 2", null));
		ok(publicarModelo(modelo("Regra da versão 3"), "versão 3", null));
		var volta = ok(admin("POST", ESTETICA + "/versoes/2/voltar", "motivo", "voltando"));
		assertThat(volta.path("versao").asInt()).isEqualTo(4);
		assertThat(ok(obter(ESTETICA + "/versoes/4", tokenDaEquipe())).path("regras").asString()).isEqualTo("Regra da versão 2");
		assertThat(ok(obter(ESTETICA + "/versoes", tokenDaEquipe()))).hasSize(4);
		assertThat(ok(obter(ESTETICA + "/versoes/1", tokenDaEquipe())).path("regras").asString()).contains("Regras da área");
	}

	@Test
	void um_segmento_novo_nasce_pelo_rascunho_e_a_previa_do_modelo_usa_as_regras_fixas_publicadas() {
		var rascunho = modelo("Regra do segmento novo");
		var salvo = ok(enviar("PUT", "/api/equipe/ia/segmentos/odonto/rascunho", tokenDaEquipe(), JSON.writeValueAsString(rascunho)));
		assertThat(salvo.path("publicada").isNull()).isTrue();
		assertThat(salvo.path("rascunho").path("regras").asString()).isEqualTo("Regra do segmento novo");
		var lista = ok(obter("/api/equipe/ia/segmentos", tokenDaEquipe()));
		assertThat(lista).hasSize(2);
		assertThat(lista.get(1).path("segmento").asString()).isEqualTo("odonto");
		assertThat(lista.get(1).path("com_rascunho").asBoolean()).isTrue();
		assertThat(lista.get(1).path("versao").isNull()).isTrue();
		var previa = ok(enviar("POST", "/api/equipe/ia/segmentos/odonto/previa", tokenDaEquipe(), JSON.writeValueAsString(rascunho)));
		var system = previa.path("system");
		assertThat(system).hasSize(4);
		assertThat(system.get(0).path("text").asString()).isEqualTo(IaNaNuvem.REGRAS);
		assertThat(system.get(1).path("text").asString()).contains("Regra do segmento novo");
		assertThat(system.get(2).path("text").asString()).contains("Instruções novas");
		assertThat(system.get(3).path("text").asString()).contains("## Serviços e preços").contains("Limpeza de pele");
		assertThat(ok(publicarModelo2("odonto", rascunho)).path("versao").asInt()).isEqualTo(1);
		assertThat(ok(obter("/api/equipe/ia/segmentos/odonto", tokenDaEquipe())).path("rascunho").isNull()).as("publicar apaga o rascunho").isTrue();
		assertThat(status(enviar("DELETE", "/api/equipe/ia/segmentos/odonto/rascunho", tokenDaEquipe(), (String) null))).isEqualTo(204);
	}

	private MvcResult publicarModelo2(String segmento, Map<String, Object> corpo) {
		var c = new java.util.LinkedHashMap<>(corpo);
		c.put("motivo", "primeira versão");
		return enviar("POST", "/api/equipe/ia/segmentos/" + segmento + "/publicar", tokenDaEquipe(), JSON.writeValueAsString(c));
	}

	// --- ajustes padrão ---

	@Test
	void ajustes_padrao_comecam_nos_valores_de_fabrica_e_cada_publicacao_vira_versao_com_motivo() {
		var inicial = ok(obter(AJUSTES, tokenDaEquipe()));
		assertThat(inicial.path("publicada").isNull()).isTrue();
		assertThat(inicial.path("valores").path("agrupamento_s").asInt()).isEqualTo(8);
		assertThat(inicial.path("valores").path("max_turnos_ia").asInt()).isEqualTo(12);
		assertThat(inicial.path("valores").path("ia_modelo").asString()).isEqualTo(IaNaNuvem.MODELO_PADRAO);
		assertThat(inicial.path("campos")).hasSize(7);
		assertThat(inicial.path("modelos")).isNotEmpty();
		var novo = ok(admin("PUT", AJUSTES, "ajustes", Map.of("agrupamento_s", 15, "limite_diario_usd", 2.5), "motivo", "mais tempo para juntar"));
		assertThat(novo.path("publicada").path("versao").asInt()).isEqualTo(1);
		assertThat(novo.path("valores").path("agrupamento_s").asInt()).isEqualTo(15);
		assertThat(novo.path("valores").path("limite_diario_usd").asDouble()).isEqualTo(2.5);
		assertThat(novo.path("valores").path("carencia_s").asInt()).as("o que não veio fica no valor de fábrica").isEqualTo(120);
		var segunda = ok(admin("PUT", AJUSTES, "ajustes", Map.of("max_turnos_ia", 20), "motivo", "mais turnos"));
		assertThat(segunda.path("valores").path("agrupamento_s").asInt()).isEqualTo(8);
		assertThat(segunda.path("historico")).hasSize(2);
	}

	@Test
	void ajustes_padrao_invalidos_dao_422_e_nada_e_publicado() {
		for (Map<String, Object> ajustes : List.of(Map.<String, Object>of("agrupamento_s", 1), Map.<String, Object>of("max_turnos_ia", 51),
				Map.<String, Object>of("carencia_s", "10"), Map.<String, Object>of("limite_diario_usd", -1),
				Map.<String, Object>of("limite_diario_usd", 10000.01), Map.<String, Object>of("limite_diario_usd", 1e308),
				Map.<String, Object>of("limite_diario_usd", "5"),
				Map.<String, Object>of("ia_modelo", "modelo-que-nao-existe"),
				Map.<String, Object>of("desconhecido", 1))) {
			assertThat(status(admin("PUT", AJUSTES, "ajustes", ajustes, "motivo", "teste"))).as(ajustes.toString()).isEqualTo(422);
		}
		assertThat(status(admin("PUT", AJUSTES, "ajustes", Map.of("agrupamento_s", 10), "motivo", ""))).isEqualTo(422);
		assertThat(status(admin("PUT", AJUSTES, "motivo", "sem ajustes"))).isEqualTo(422);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_modelo_segmento_versao WHERE segmento = 'ajustes_padrao'")).isZero();
	}

	// --- fix-modelos-sem-forcado ---

	@Test
	void caf2_2_a_lista_de_modelos_dos_ajustes_vem_sem_os_que_recusam_ferramenta_forcada() {
		var ids = new java.util.ArrayList<String>();
		ok(obter(AJUSTES, tokenDaEquipe())).path("modelos").forEach(m -> ids.add(m.path("id").asString()));
		assertThat(ids).isNotEmpty().contains("claude-sonnet-5").doesNotContain("claude-opus-5-5", "claude-fable-5-1", "claude-sonnet-5-5");
	}

	/** CAX16.10 (spec X lote 4, DXL4.17): a lista dos Ajustes padrão traz só os modelos de uso corrente e o padrão em vigor; a validação da publicação segue a lista inteira. */
	@Test
	void cax16_10_a_lista_dos_ajustes_padrao_traz_so_os_tres_modelos_e_o_padrao_em_vigor() {
		var ids = new java.util.ArrayList<String>();
		ok(obter(AJUSTES, tokenDaEquipe())).path("modelos").forEach(m -> ids.add(m.path("id").asString()));
		assertThat(ids).as("o padrão em vigor (%s) é um dos três", IaNaNuvem.MODELO_PADRAO).containsExactlyInAnyOrder("claude-sonnet-5", "claude-opus-5",
				"claude-haiku-4-5");
		// com um modelo antigo já publicado como padrão, ele continua na lista para o campo não ficar sem a opção escolhida
		publicacao.publicarSegmento(SEGMENTO_AJUSTES, new br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas.ModeloParaPublicar(
				"Ajustes padrão", "r", "", "[]", "[]", "", "{\"ia_modelo\":\"claude-opus-5-5\",\"limite_diario_usd\":1.0}"), "antes da mudança", 1L, null);
		var depois = new java.util.ArrayList<String>();
		ok(obter(AJUSTES, tokenDaEquipe())).path("modelos").forEach(m -> depois.add(m.path("id").asString()));
		assertThat(depois).containsExactlyInAnyOrder("claude-sonnet-5", "claude-opus-5", "claude-haiku-4-5", "claude-opus-5-5");
	}

	@Test
	void caf3_2_ajustes_com_modelo_recusado_ja_publicado_republicam_sem_mudar_o_modelo_mas_trocar_para_outro_recusado_da_422() {
		publicacao.publicarSegmento(SEGMENTO_AJUSTES, new br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas.ModeloParaPublicar(
				"Ajustes padrão", "r", "", "[]", "[]", "", "{\"ia_modelo\":\"claude-opus-5-5\",\"limite_diario_usd\":1.0}"), "antes da mudança", 1L, null);
		assertThat(status(admin("PUT", AJUSTES, "ajustes", Map.of("ia_modelo", "claude-opus-5-5", "limite_diario_usd", 2.5), "motivo", "só o limite")))
				.as("o painel reenvia o modelo já publicado").isEqualTo(200);
		assertThat(status(admin("PUT", AJUSTES, "ajustes", Map.of("ia_modelo", "claude-fable-5-1", "limite_diario_usd", 2.5), "motivo", "troca")))
				.as("outro recusado é novo").isEqualTo(422);
		assertThat(status(admin("PUT", AJUSTES, "ajustes", Map.of("ia_modelo", "claude-sonnet-5", "limite_diario_usd", 2.5), "motivo", "padrão")))
				.isEqualTo(200);
		assertThat(status(admin("PUT", AJUSTES, "ajustes", Map.of("ia_modelo", "claude-opus-5-5"), "motivo", "volta ao recusado")))
				.as("já não é o publicado").isEqualTo(422);
	}

	@Test
	void caf3_2_segmento_com_modelo_recusado_ja_publicado_republica_sem_mudar_o_modelo_mas_trocar_para_outro_recusado_da_422() {
		publicacao.publicarSegmento("estetica", new br.com.confirmia.assistente.base.equipe.ia.PublicacaoDasCamadas.ModeloParaPublicar("Estética", "r",
				"i", "[]", "[]", "m", "{\"ia_modelo\":\"claude-opus-5-5\",\"limite_diario_usd\":1.0}"), "antes da mudança", 1L, 1);
		var mesmo = modelo("Regra nova");
		mesmo.put("ajustes", Map.of("ia_modelo", "claude-opus-5-5", "limite_diario_usd", 2.5));
		assertThat(status(publicarModelo(mesmo, "só o limite", null))).isEqualTo(200);
		var outro = modelo("Regra nova 2");
		outro.put("ajustes", Map.of("ia_modelo", "claude-fable-5-1"));
		assertThat(status(publicarModelo(outro, "troca", null))).isEqualTo(422);
	}
}
