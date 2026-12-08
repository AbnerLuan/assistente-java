package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * QA adversarial do painel (spec P, D3, D14, D18, CAP.1, CAP.2, CAP.14): o modo vem do servidor e quebra para o lado seguro; cliente suspenso entra e encerrado não; o link de suporte
 * vem só da configuração, é só link e nunca envia nada; os primeiros passos são calculados só com fatos do próprio cliente; PESSOAL e token ruim não alcançam a rota.
 */
// Provedor de IA configurado (nuvem): sem ele a IA "não responde" (sem_provedor) e o passo "ia" não fecha
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.atendimento.provedor=nuvem",
		"assistente.anthropic-api-key=chave-sintetica-de-teste"})
class PainelDoClienteQaTest extends BaseDoPainelDoCliente {

	private String tokenDeB;

	@BeforeEach
	void usuarios() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
	}

	private JsonNode painel(String token) {
		var r = painelComo(token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void cap2_a_sessao_de_acesso_da_equipe_ao_cliente_da_instalacao_nao_vira_painel_do_cliente() {
		var abertura = abrirAcesso(tokenDoDonoDaEquipe(), 1, "ver", null);
		if (status(abertura) == 201) {
			var corpo = painel(tokenDaResposta(abertura));
			assertThat(corpo.get("modo").asString()).isEqualTo("operacao");
			assertThat(corpo.get("ver_como").isNull()).as("a instalação não tem 'ver como' no painel do cliente").isTrue();
		}
		else {
			assertThat(status(abertura)).isBetween(400, 499);
		}
	}

	@Test
	void cap2_cliente_suspenso_entra_e_ve_o_painel_e_encerrado_recebe_o_401_de_hoje() {
		criarCliente(3, "Clinica Suspensa", "suspenso");
		String suspenso = usuarioDoCliente(3, 390, "sus.c", funcoesDoCliente());
		assertThat(painel(suspenso).get("modo").asString()).isEqualTo("cliente");
		criarCliente(4, "Clinica Encerrada", "encerrado");
		String encerrado = usuarioDoCliente(4, 490, "enc.d", funcoesDoCliente());
		assertThat(status(painelComo(encerrado))).isEqualTo(401);
	}

	@Test
	void cap2_usuario_sem_nenhuma_funcao_ou_so_com_funcoes_tecnicas_so_tem_a_conta_no_menu_e_nao_e_responsavel() {
		String vazio = usuarioDoCliente(2, 291, "vazio.b", Map.of());
		var corpo = painel(vazio);
		assertThat(corpo.get("modo").asString()).isEqualTo("cliente");
		assertThat(corpo.get("menu").toString()).isEqualTo("[\"conta\"]");
		assertThat(corpo.get("responsavel").asBoolean()).isFalse();
		String tecnico = usuarioDoCliente(2, 292, "tec.b",
				todasAsFuncoes().entrySet().stream().filter(e -> br.com.confirmia.assistente.base.seguranca.FuncoesDoCliente.tecnica(e.getKey()))
						.collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
		var doTecnico = painel(tecnico);
		assertThat(doTecnico.get("menu").toString()).as("função técnica gravada nunca vira item de menu").isEqualTo("[\"conta\"]");
	}

	@Test
	void d18_a_sessao_de_acesso_editar_tem_o_menu_inteiro_como_o_dono_da_clinica() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "conferir a configuracao a pedido"));
		var corpo = painel(acesso);
		// P2 (D4): a equipe em acesso editar tem as duas telas novas, "Configurar a IA" e "Meu WhatsApp"; P4 (D16): e a "Equipe"
		assertThat(corpo.get("menu").toString())
				.isEqualTo("[\"inicio\",\"indicadores\",\"conversas\",\"esperando\",\"configurar\",\"whatsapp\",\"equipe\",\"conta\"]");
		assertThat(corpo.get("ver_como").get("modo").asString()).isEqualTo("editar");
	}

	@Test
	void d18_o_acesso_encerrado_perde_o_painel_na_hora() {
		var abertura = abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null);
		String acesso = tokenDaResposta(abertura);
		assertThat(status(painelComo(acesso))).isEqualTo(200);
		long id = acessoDoToken(acesso);
		assertThat(status(pedirFora("DELETE", "/api/equipe/acessos/" + id, tokenDoDonoDaEquipe(), null))).isIn(200, 204);
		assertThat(status(painelComo(acesso))).isEqualTo(401);
	}

	@Test
	void cap2_o_painel_nao_aceita_escrita_e_o_corpo_so_tem_as_chaves_do_contrato() {
		for (String metodo : new String[]{"POST", "PUT", "DELETE", "PATCH"}) {
			assertThat(status(pedirFora(metodo, "/api/cliente/painel", tokenDeB, "{}"))).as(metodo).isIn(404, 405);
		}
		var chaves = new java.util.ArrayList<String>();
		painel(tokenDeB).propertyNames().forEach(chaves::add);
		assertThat(chaves).containsExactly("modo", "cliente", "responsavel", "ver_como", "menu", "primeiros_passos", "suporte",
				"numeros_limite", "ia_por_numero", "ativacao");
	}

	@Test
	void cap2_token_ruim_nunca_alcanca_o_painel() {
		assertThat(status(painelComo(null))).isEqualTo(401);
		assertThat(status(painelComo("a.b.c"))).isEqualTo(401);
		assertThat(status(painelComo(tokenDoUsuario(USUARIO_DE_B, 99)))).isEqualTo(401);
		assertThat(status(painelComo(tokenDoUsuario(424242)))).as("usuário que não existe").isEqualTo(401);
		String expirado = assinar(CABECALHO, payload("\"u:" + USUARIO_DE_B + "\"", "1", relogio.instant().getEpochSecond() - 1), SEGREDO);
		assertThat(status(painelComo(expirado))).isEqualTo(401);
	}

	@Test
	void cap2_o_painel_de_a_nunca_mostra_o_nome_de_b_e_o_de_b_nunca_mostra_o_de_a() {
		String tokenDeA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente());
		assertThat(texto(painelComo(tokenDeA))).doesNotContain("Clinica Sintetica B");
		assertThat(corpo(painelComo(tokenDeB)).get("cliente").get("nome").asString()).isEqualTo("Clinica Sintetica B");
	}

	// ----- suporte (link da configuração; só link) -----

	@Test
	void d_suporte_e_so_o_link_do_whatsapp_da_empresa_com_o_texto_pronto_e_nao_grava_nem_envia_nada() {
		long enviadasAntes = Long.parseLong(comoSuperusuario("SELECT count(*) FROM mensagem_enviada"));
		long mensagensAntes = Long.parseLong(comoSuperusuario("SELECT count(*) FROM mensagem"));
		var suporte = painel(tokenDeB).get("suporte");
		var chaves = new java.util.ArrayList<String>();
		suporte.propertyNames().forEach(chaves::add);
		assertThat(chaves).containsExactly("whatsapp", "link");
		URI link = URI.create(suporte.get("link").asString());
		assertThat(link.getScheme()).isEqualTo("https");
		assertThat(link.getHost()).isEqualTo("wa.me");
		assertThat(link.getPath()).isEqualTo("/" + WHATSAPP_FICTICIO_DO_SUPORTE);
		assertThat(URLDecoder.decode(link.getRawQuery().substring("text=".length()), StandardCharsets.UTF_8))
				.isEqualTo("Olá! Preciso de ajuda com o Deu Retorno.");
		for (int i = 0; i < 3; i++) {
			painel(tokenDeB);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM mensagem_enviada")).isEqualTo(String.valueOf(enviadasAntes));
		assertThat(comoSuperusuario("SELECT count(*) FROM mensagem")).isEqualTo(String.valueOf(mensagensAntes));
	}

	@Test
	void d_suporte_nao_aparece_na_operacao_nem_para_a_equipe_sem_acesso() {
		String tokenDeA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente());
		assertThat(painel(tokenDeA).get("suporte").isNull()).isTrue();
		assertThat(painel(tokenDoDonoDaEquipe()).get("suporte").isNull()).isTrue();
	}

	@Test
	void d_suporte_o_numero_da_configuracao_so_aceita_digitos_e_o_vazio_some_com_o_link() {
		for (String ruim : new String[]{"+5500000000000", "55 00000 0000", "https://evil.example.com", "abc", "123", "5500000000000000000",
				"5500000000000/../x", "55000000000\n0"}) {
			assertThatThrownBy(() -> new PainelDoClienteProperties(true, ruim)).as(ruim).isInstanceOf(IllegalArgumentException.class);
		}
		assertThat(new PainelDoClienteProperties(true, "").suporteWhatsapp()).isEmpty();
		assertThat(new PainelDoClienteProperties(true, "  5500000000000  ").suporteWhatsapp()).isEqualTo("5500000000000");
		assertThat(new PainelDoClienteProperties(false, "5500000000000").ativo()).isFalse();
	}

	// ----- primeiros passos (D14) -----

	private String passos(String token) {
		return painel(token).get("primeiros_passos").toString();
	}

	@Test
	void d14_numero_desativado_ou_desconectado_nao_conta_como_conectado() {
		numeroDoCliente(2, 201, "atend-b1", "desconectado");
		assertThat(passos(tokenDeB)).contains("{\"passo\":\"conectar\",\"feito\":false}");
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE numero SET status = 'conectado', ativo = false WHERE id = 201");
		assertThat(passos(tokenDeB)).as("conectado mas desativado").contains("{\"passo\":\"conectar\",\"feito\":false}");
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE numero SET ativo = true WHERE id = 201");
		assertThat(passos(tokenDeB)).contains("{\"passo\":\"conectar\",\"feito\":true}");
	}

	@Test
	void d14_o_texto_das_instrucoes_nunca_marca_o_passo_e_salvar_configurar_a_ia_com_unicode_marca() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		for (String texto : new String[]{"", "   ", " \n\t ", "Atendemos limpeza de pele \uD83D\uDC85"}) {
			PostgresDeTeste.compartilhado().semearComoDono(2,
					"UPDATE atendimento_config SET ia_instrucoes = E'" + texto.replace("\n", "\\n").replace("\t", "\\t") + "' WHERE numero_id = 201");
			assertThat(passos(tokenDeB)).as("[" + texto + "]").contains("{\"passo\":\"instrucoes\",\"feito\":false}");
		}
		String configurador = usuarioDoCliente(2, 296, "cfg.b", Map.of("cliente_config", "editar"));
		var r = pedirFora("PUT", "/api/cliente/atendimento/201", configurador, "{\"instrucoes\":\"Atendemos limpeza de pele \uD83D\uDC85\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(passos(tokenDeB)).contains("{\"passo\":\"instrucoes\",\"feito\":true}");
	}

	@Test
	void d14_o_termo_e_conferido_no_aceite_e_o_cartao_so_some_com_os_quatro_passos() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO painel_do_cliente (instrucoes_revisadas_em) VALUES (now())",
				"UPDATE atendimento_config SET ia_base = E'## Serviços e preços\nLimpeza de pele: R$ 150' WHERE numero_id = 201");
		assertThat(passos(tokenDeB)).contains("{\"passo\":\"termo\",\"feito\":false}").contains("{\"passo\":\"teste\",\"feito\":false}");
		conversaComResposta(2, 291, 201, "5542999991291@s.whatsapp.net", "2026-10-14T21:00:00", 2);
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE mensagem SET wa_msg_id = 'w-b' WHERE conversa_id = 291 AND papel = 'assistant'",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (201, 'w-b', 291, now())");
		assertThat(painel(tokenDeB).get("primeiros_passos").isNull()).as("sem o aceite do termo o cartão fica").isFalse();
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')");
		assertThat(painel(tokenDeB).get("primeiros_passos").isNull()).isTrue();
	}

	@Test
	void d14_dois_numeros_do_cliente_basta_um_conectado_e_o_de_outro_cliente_nunca_ajuda() {
		// U5 lote 2: o passo olha o número principal (sem marcado, o primeiro); o segundo conectado não basta
		numeroDoCliente(2, 201, "atend-b1", "desconectado");
		numeroDoCliente(2, 202, "atend-b2", "conectado");
		assertThat(passos(tokenDeB)).contains("{\"passo\":\"conectar\",\"feito\":false}");
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE numero SET principal = true WHERE id = 202");
		assertThat(passos(tokenDeB)).contains("{\"passo\":\"conectar\",\"feito\":true}");
		PostgresDeTeste.compartilhado().semearComoDono(2, "DELETE FROM numero WHERE id = 202");
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		assertThat(passos(tokenDeB)).contains("{\"passo\":\"conectar\",\"feito\":false}");
	}

	@Test
	void d14_o_usuario_sem_funcao_alguma_tambem_recebe_o_cartao_so_com_fatos_do_proprio_cliente() {
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		String vazio = usuarioDoCliente(2, 291, "vazio.b", Map.of());
		assertThat(passos(vazio)).contains("{\"passo\":\"conectar\",\"feito\":false}");
	}
}
