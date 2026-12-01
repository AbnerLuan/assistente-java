package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAP.1 e CAP.2 (spec P, D3 e D18), com a chave ligada: o modo é do servidor. O cliente da instalação e o membro da equipe sem acesso ficam em {@code operacao}; o usuário de um
 * cliente que não é o da instalação, e a sessão de acesso da equipe a ele, veem o painel do cliente.
 */
// Provedor de IA configurado (nuvem): sem ele a IA "não responde" (sem_provedor) e o passo "ia" não fecha
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.atendimento.provedor=nuvem",
		"assistente.anthropic-api-key=chave-sintetica-de-teste"})
class PainelDoClienteControllerTest extends BaseDoPainelDoCliente {

	private String tokenDeB;

	@BeforeEach
	void usuarios() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
	}

	@Test
	void cap2_usuario_do_cliente_da_instalacao_continua_em_operacao() {
		String token = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente());
		var r = painelComo(token);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("modo").asString()).isEqualTo("operacao");
		assertThat(corpo(r).get("cliente").isNull()).isTrue();
		assertThat(corpo(r).get("menu")).isEmpty();
	}

	@Test
	void cap2_membro_da_equipe_sem_acesso_fica_em_operacao() {
		var r = painelComo(tokenDoDonoDaEquipe());
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("modo").asString()).isEqualTo("operacao");
		assertThat(corpo(painelComo(tokenDoDono())).get("modo").asString()).as("o dono de antes da F4").isEqualTo("operacao");
	}

	@Test
	void cap2_usuario_de_outro_cliente_ve_o_painel_do_cliente_com_menu_pelas_funcoes() {
		var r = painelComo(tokenDeB);
		assertThat(status(r)).isEqualTo(200);
		var corpo = corpo(r);
		assertThat(corpo.get("modo").asString()).isEqualTo("cliente");
		assertThat(corpo.get("cliente").get("nome").asString()).isEqualTo("Clinica Sintetica B");
		assertThat(corpo.get("cliente").get("tem_logo").asBoolean()).isFalse();
		assertThat(corpo.get("responsavel").asBoolean()).isTrue();
		assertThat(corpo.get("ver_como").isNull()).isTrue();
		// P2 (D4): quem tem a função numeros ganha "Meu WhatsApp" no menu; "Configurar a IA" vem de cliente_config (o responsável de B aqui não a tem)
		assertThat(corpo.get("menu").toString()).isEqualTo("[\"inicio\",\"indicadores\",\"conversas\",\"esperando\",\"whatsapp\",\"conta\"]");
		// sem a fila e sem a exclusão, o menu encolhe e a pessoa não é o responsável
		String recepcao = usuarioDoCliente(2, 291, "rita.b", Map.of("atendimento_conversas", "editar", "atendimento_indicadores", "ver"));
		var menor = corpo(painelComo(recepcao));
		assertThat(menor.get("menu").toString()).isEqualTo("[\"inicio\",\"indicadores\",\"conversas\",\"conta\"]");
		assertThat(menor.get("responsavel").asBoolean()).isFalse();
	}

	@Test
	void cap2_a_sessao_de_acesso_da_equipe_a_b_ve_o_painel_do_cliente_com_o_modo_do_acesso() {
		for (String modo : new String[]{"ver", "editar"}) {
			var abertura = abrirAcesso(tokenDoDonoDaEquipe(), 2, modo, modo.equals("editar") ? "conferir a configuracao a pedido" : null);
			assertThat(status(abertura)).isEqualTo(201);
			var r = painelComo(tokenDaResposta(abertura));
			assertThat(status(r)).isEqualTo(200);
			assertThat(corpo(r).get("modo").asString()).isEqualTo("cliente");
			assertThat(corpo(r).get("ver_como").get("modo").asString()).isEqualTo(modo);
			assertThat(corpo(r).get("cliente").get("nome").asString()).isEqualTo("Clinica Sintetica B");
		}
	}

	@Test
	void cap2_o_suporte_e_um_link_do_whatsapp_da_configuracao_e_nao_do_codigo() {
		var suporte = corpo(painelComo(tokenDeB)).get("suporte");
		assertThat(suporte.get("whatsapp").asString()).isEqualTo(WHATSAPP_FICTICIO_DO_SUPORTE);
		assertThat(suporte.get("link").asString()).startsWith("https://wa.me/" + WHATSAPP_FICTICIO_DO_SUPORTE + "?text=");
	}

	@Test
	void cap10_com_a_troca_de_senha_pendente_o_painel_ainda_diz_o_modo() {
		criarUsuarioComTrocaPendente();
		var r = painelComo(tokenDoUsuario(292));
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("modo").asString()).isEqualTo("cliente");
		// e o resto continua bloqueado como hoje
		assertThat(status(obterFora("/api/cliente/inicio", tokenDoUsuario(292)))).isEqualTo(403);
	}

	private void criarUsuarioComTrocaPendente() {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (292, 'nova.b', 'Nova', 'x', true, now(), now())",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (292, 'atendimento_indicadores', 'ver')");
	}

	@Test
	void cap14_primeiros_passos_sao_conferidos_nos_fatos_do_proprio_cliente() {
		var passos = corpo(painelComo(tokenDeB)).get("primeiros_passos");
		assertThat(passos.toString()).isEqualTo(
				"[{\"passo\":\"termo\",\"feito\":false},{\"passo\":\"conectar\",\"feito\":false},{\"passo\":\"base\",\"feito\":false},{\"passo\":\"instrucoes\",\"feito\":false},{\"passo\":\"ia\",\"feito\":false},{\"passo\":\"teste\",\"feito\":false}]");
		// o que A faz nunca marca passo de B
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		// P2 (D14): o passo das instruções é a revisão gravada em painel_do_cliente (não mais o texto), e o termo é o aceite da versão vigente
		PostgresDeTeste.compartilhado().semearComoDono(1, "INSERT INTO painel_do_cliente (instrucoes_revisadas_em) VALUES (now())",
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')");
		conversaComResposta(1, 191, 101, "55429999191@s.whatsapp.net", "2026-10-14T21:00:00", 2);
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE mensagem SET wa_msg_id = 'w-a' WHERE conversa_id = 191 AND papel = 'assistant'",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (101, 'w-a', 191, now())");
		assertThat(corpo(painelComo(tokenDeB)).get("primeiros_passos").toString()).isEqualTo(passos.toString());
		// B conecta, revisa as instruções e a IA responde: o cartão some
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		// spec I, I4 (D7): o passo da base é "Serviços e preços" escrito na base do número
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET ia_base = E'## Serviços e preços\nLimpeza de pele: R$ 150' WHERE numero_id = 201",
				"INSERT INTO painel_do_cliente (instrucoes_revisadas_em) VALUES (now())",
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')");
		conversaComResposta(2, 291, 201, "55429999291@s.whatsapp.net", "2026-10-14T21:00:00", 2);
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE mensagem SET wa_msg_id = 'w-b' WHERE conversa_id = 291 AND papel = 'assistant'",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (201, 'w-b', 291, now())");
		assertThat(corpo(painelComo(tokenDeB)).get("primeiros_passos").isNull()).isTrue();
	}

	@Test
	void cap14_cada_passo_vira_feito_sozinho() {
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		assertThat(corpo(painelComo(tokenDeB)).get("primeiros_passos").toString()).contains("{\"passo\":\"conectar\",\"feito\":true}")
				.contains("{\"passo\":\"instrucoes\",\"feito\":false}");
		// o texto das instruções não marca o passo (P2, D14): só a revisão (salvar Configurar a IA ou "revisei")
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE atendimento_config SET ia_instrucoes = 'Atendemos de segunda a sexta' WHERE numero_id = 201");
		assertThat(corpo(painelComo(tokenDeB)).get("primeiros_passos").toString()).contains("{\"passo\":\"instrucoes\",\"feito\":false}");
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO painel_do_cliente (instrucoes_revisadas_em) VALUES (now())");
		assertThat(corpo(painelComo(tokenDeB)).get("primeiros_passos").toString()).contains("{\"passo\":\"instrucoes\",\"feito\":true}")
				.contains("{\"passo\":\"teste\",\"feito\":false}");
	}
}
