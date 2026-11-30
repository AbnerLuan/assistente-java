package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CAU5.17.2 a CAU5.17.5 (spec U5 lote 6, U17): a marca de "não lida" é por pessoa. Abrir o detalhe marca como lida para quem abriu; outro usuário do mesmo cliente continua vendo a conversa
 * como não lida; mensagem nova do contato volta a marcar, a da IA não; a equipe (conta própria e "ver como") não grava marca nem vê a conversa como lida pelo cliente; o outro cliente não
 * enxerga nem altera nada.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class LeituraPorPessoaTest extends BaseDoPainelDoCliente {

	private static final long OUTRO_DE_B = 291;
	private static final String CONTATO = "5542999990011@s.whatsapp.net";

	private String tokenDaBia;
	private String tokenDoCaio;
	private String tokenDeA;

	@BeforeEach
	void cenario() {
		tokenDaBia = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
		tokenDoCaio = usuarioDoCliente(2, OUTRO_DE_B, "caio.b", funcoesDoCliente());
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		// a mensagem do contato é a primeira; a da IA vem depois
		conversaComResposta(2, 211, 201, CONTATO, "2026-10-14T20:00:00", 1);
		tokenDeA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", funcoesDoCliente());
		numeroDoCliente(1, 101, "atend-a1", "conectado");
		conversaComResposta(1, 111, 101, "5542999990022@s.whatsapp.net", "2026-10-14T20:00:00", 1);
	}

	private JsonNode lista(String token) {
		var r = obterFora("/api/atendimento/conversas", token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private boolean naoLida(String token, long conversa) {
		for (JsonNode c : lista(token)) {
			if (c.path("conversa_id").asLong() == conversa) {
				assertThat(c.path("nao_lida").isBoolean()).as("nao_lida é sempre booleano").isTrue();
				return c.path("nao_lida").asBoolean();
			}
		}
		throw new AssertionError("a conversa " + conversa + " não está na lista");
	}

	private void abrir(String token, long conversa) {
		var r = obterFora("/api/atendimento/conversas/" + conversa, token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).path("nao_lida").asBoolean()).as("depois de lida").isFalse();
	}

	private void mensagemNova(long cliente, long conversa, String papel, String conteudo) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + conversa + ", '"
						+ (cliente == 2 ? CONTATO : "5542999990022@s.whatsapp.net") + "', '" + papel + "', '" + conteudo + "', '2026-10-15T14:00:00')");
	}

	@Test
	void cau5_17_2_abrir_marca_so_para_quem_abriu() {
		assertThat(naoLida(tokenDaBia, 211)).as("há mensagem do contato que ninguém leu").isTrue();
		assertThat(naoLida(tokenDoCaio, 211)).isTrue();

		abrir(tokenDaBia, 211);

		assertThat(naoLida(tokenDaBia, 211)).as("a Bia abriu").isFalse();
		assertThat(naoLida(tokenDoCaio, 211)).as("o Caio não").isTrue();
		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura WHERE tenant_id = 2 AND usuario_id = " + USUARIO_DE_B)).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura WHERE usuario_id = " + OUTRO_DE_B)).isEqualTo("0");

		abrir(tokenDoCaio, 211);
		assertThat(naoLida(tokenDoCaio, 211)).isFalse();
		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura WHERE conversa_id = 211")).as("uma linha por pessoa, sem duplicar ao reabrir")
				.isEqualTo("2");
		abrir(tokenDoCaio, 211);
		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura WHERE conversa_id = 211")).isEqualTo("2");
	}

	@Test
	void cau5_17_3_mensagem_do_contato_depois_da_leitura_marca_de_novo_e_a_da_ia_nao() {
		abrir(tokenDaBia, 211);
		assertThat(naoLida(tokenDaBia, 211)).isFalse();

		mensagemNova(2, 211, "assistant", "resposta da IA");
		mensagemNova(2, 211, "atendente", "resposta da equipe");
		assertThat(naoLida(tokenDaBia, 211)).as("a IA e a equipe respondendo não marcam").isFalse();

		mensagemNova(2, 211, "user", "voltei");
		assertThat(naoLida(tokenDaBia, 211)).as("o contato escreveu depois da leitura").isTrue();

		long antes = Long.parseLong(comoSuperusuario("SELECT lida_ate_mensagem_id FROM conversa_leitura WHERE usuario_id = " + USUARIO_DE_B));
		abrir(tokenDaBia, 211);
		assertThat(naoLida(tokenDaBia, 211)).isFalse();
		assertThat(Long.parseLong(comoSuperusuario("SELECT lida_ate_mensagem_id FROM conversa_leitura WHERE usuario_id = " + USUARIO_DE_B)))
				.as("a marca só avança")
				.isGreaterThan(antes);
	}

	@Test
	void cau5_17_4_a_equipe_nao_grava_marca_e_ve_tudo_como_lido() {
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		assertThat(naoLida(acesso, 211)).as("a equipe vê falso").isFalse();
		var detalhe = obterFora("/api/atendimento/conversas/211", acesso);
		assertThat(status(detalhe)).isEqualTo(200);
		assertThat(corpo(detalhe).path("nao_lida").asBoolean()).isFalse();

		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura")).as("a equipe não grava marca").isEqualTo("0");
		assertThat(naoLida(tokenDaBia, 211)).as("e a conversa segue não lida para o cliente").isTrue();
		assertThat(naoLida(tokenDoCaio, 211)).isTrue();
	}

	@Test
	void cau5_17_5_a_marca_de_um_cliente_nao_aparece_nem_se_grava_no_outro() {
		abrir(tokenDaBia, 211);
		assertThat(naoLida(tokenDaBia, 211)).isFalse();
		assertThat(naoLida(tokenDeA, 111)).as("a conversa do cliente A segue não lida para a pessoa de A").isTrue();
		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura WHERE tenant_id = 1")).isEqualTo("0");

		// a pessoa de A não abre a conversa de B (404) e isso não deixa marca; a de B não marca a de A
		assertThat(status(obterFora("/api/atendimento/conversas/211", tokenDeA))).isEqualTo(404);
		assertThat(status(obterFora("/api/atendimento/conversas/111", tokenDaBia))).isEqualTo(404);
		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura WHERE conversa_id = 111")).isEqualTo("0");

		abrir(tokenDeA, 111);
		assertThat(naoLida(tokenDeA, 111)).isFalse();
		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura WHERE tenant_id = 1 AND conversa_id = 111")).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura WHERE tenant_id = 2")).isEqualTo("1");
	}

	/** CAU5.17.1 pela conta do cliente: o número com pontuação acha a conversa, também pela forma sem o 9, e não vaza para outro cliente. */
	@Test
	void cau5_17_1_busca_por_telefone_pela_conta_do_cliente() {
		for (String termo : new String[]{"(42) 99999-0011", "+55 42 99999 0011", "(42) 9999-0011"}) {
			var r = obterFora("/api/atendimento/conversas?busca=" + termo, tokenDaBia);
			assertThat(status(r)).as(termo).isEqualTo(200);
			assertThat(corpo(r).size()).as(termo).isEqualTo(1);
			assertThat(corpo(r).get(0).path("conversa_id").asLong()).isEqualTo(211);
			var deA = obterFora("/api/atendimento/conversas?busca=" + termo, tokenDeA);
			assertThat(corpo(deA).size()).as("o cliente A não acha a conversa de B").isZero();
		}
	}

	@Test
	void a_marca_cai_com_a_conversa_e_com_o_usuario() {
		abrir(tokenDaBia, 211);
		abrir(tokenDoCaio, 211);
		comoSuperusuarioExecutar("DELETE FROM painel_usuario WHERE id = " + OUTRO_DE_B);
		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura")).isEqualTo("1");
		comoSuperusuarioExecutar("DELETE FROM conversa WHERE id = 211");
		assertThat(comoSuperusuario("SELECT count(*) FROM conversa_leitura")).isEqualTo("0");
	}
}
