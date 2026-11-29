package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes.Rota;
import br.com.confirmia.assistente.base.seguranca.FuncoesDoCliente;

/**
 * CAP.3 (spec P, D5): a barreira das funções técnicas, no servidor e sem chave. O usuário de um cliente que não é o da instalação, com <b>todas</b> as funções gravadas por SQL, recebe
 * {@code 403 {"detail": "<função>"}} em cada rota de cada função técnica (lidas do catálogo, não de lista à mão); o da instalação, com as mesmas funções, passa; gravar função técnica
 * para o usuário de B pela rota de usuários dá 422.
 */
class FuncoesDoClienteTest extends BaseDoPainelDoCliente {

	private record Chamada(String funcao, Rota rota) {
	}

	/** Cada rota de cada função técnica do catálogo, no perfil ATENDIMENTO. */
	private static List<Chamada> rotasTecnicas() {
		var chamadas = new ArrayList<Chamada>();
		for (String funcao : CatalogoDePermissoes.funcoesDoPerfil("ATENDIMENTO")) {
			if (FuncoesDoCliente.tecnica(funcao)) {
				var f = CatalogoDePermissoes.FUNCOES.get(funcao);
				f.ver().forEach(r -> chamadas.add(new Chamada(funcao, r)));
				f.editar().forEach(r -> chamadas.add(new Chamada(funcao, r)));
			}
		}
		return chamadas;
	}

	private MvcResult chamar(Chamada c, String token) {
		String url = c.rota().caminho().replaceAll("[{][^}]*[}]", "999999");
		boolean semCorpo = c.rota().metodo().equals("GET") || c.rota().metodo().equals("DELETE");
		return pedirFora(c.rota().metodo(), url, token, semCorpo ? null : "{}");
	}

	@Test
	void cap3_o_catalogo_tem_as_sete_funcoes_tecnicas_e_nenhuma_do_cliente() {
		assertThat(FuncoesDoCliente.TECNICAS).containsExactlyInAnyOrder("conversas", "atendimento_config", "atendimento_sombra", "atendimento_envio_massa",
				"atendimento_integracao", "atendimento_assistente", "logs");
		for (String doCliente : List.of("numeros", "atendimento_indicadores", "atendimento_conversas", "atendimento_envio", "atendimento_fila",
				"atendimento_bloqueios",
				"atendimento_exclusao")) {
			assertThat(FuncoesDoCliente.tecnica(doCliente)).as(doCliente).isFalse();
		}
		assertThat(rotasTecnicas()).hasSizeGreaterThan(30);
	}

	@Test
	void cap3_usuario_de_b_com_todas_as_funcoes_gravadas_recebe_403_com_a_funcao_em_cada_rota_tecnica() {
		String doDono = tokenDoDonoDaEquipe();
		String tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", todasAsFuncoes());
		int conferidas = 0;
		for (Chamada c : rotasTecnicas()) {
			// rota que o perfil nem mapeia (catálogo herdado) dá o 404 genérico até para o dono: não há o que barrar
			var doDonoResp = chamar(c, doDono);
			if (status(doDonoResp) == 404 && texto(doDonoResp).equals("{\"detail\":\"Not Found\"}")) {
				continue;
			}
			var r = chamar(c, tokenDeB);
			assertThat(status(r)).as(c.rota().toString()).isEqualTo(403);
			assertThat(texto(r)).as(c.rota().toString()).isEqualTo("{\"detail\":\"" + c.funcao() + "\"}");
			conferidas++;
		}
		assertThat(conferidas).as("rotas técnicas conferidas").isGreaterThan(25);
	}

	@Test
	void cap3_o_eu_de_b_nao_mostra_funcao_tecnica_gravada() {
		String tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", todasAsFuncoes());
		var eu = corpo(obterFora("/api/eu", tokenDeB));
		for (String tecnica : FuncoesDoCliente.TECNICAS) {
			assertThat(eu.get("permissoes").has(tecnica)).as(tecnica).isFalse();
		}
		assertThat(eu.get("permissoes").has("atendimento_conversas")).isTrue();
	}

	@Test
	void cap3_o_usuario_da_instalacao_com_as_mesmas_funcoes_continua_passando() {
		String tokenDeA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", todasAsFuncoes());
		int passou = 0;
		for (Chamada c : rotasTecnicas()) {
			// spec I1, CAI1.4: a prévia do contexto é só da equipe; usuário de cliente (inclusive o da instalação) recebe 403 por desenho, não pela barreira das funções técnicas
			if (c.rota().caminho().equals("/api/atendimento/numeros/{numero_id}/contexto")) {
				continue;
			}
			var r = chamar(c, tokenDeA);
			boolean barrada = status(r) == 403 && texto(r).equals("{\"detail\":\"" + c.funcao() + "\"}");
			assertThat(barrada).as(c.rota().toString()).isFalse();
			passou++;
		}
		assertThat(passou).isGreaterThan(30);
		assertThat(corpo(obterFora("/api/eu", tokenDeA)).get("permissoes").has("atendimento_config")).isTrue();
	}

	@Test
	void cap3_gravar_funcao_tecnica_para_usuario_de_b_pela_equipe_da_422_e_nao_grava() {
		long alvo = 291;
		PostgresDeAlvo.criar(alvo);
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "dar permissoes a pedido do cliente"));
		for (String tecnica : FuncoesDoCliente.TECNICAS) {
			var r = pedirFora("PUT", "/api/usuarios/" + alvo, acesso, "{\"permissoes\":{\"" + tecnica + "\":\"ver\"}}");
			assertThat(status(r)).as(tecnica).isEqualTo(422);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_permissao WHERE usuario_id = " + alvo)).isEqualTo("0");
		// a função do cliente grava; "nenhum" para a técnica também (é como se tira)
		var ok = pedirFora("PUT", "/api/usuarios/" + alvo, acesso, "{\"permissoes\":{\"atendimento_conversas\":\"editar\",\"atendimento_config\":\"nenhum\"}}");
		assertThat(status(ok)).isEqualTo(200);
		// e no cliente da instalação a mesma gravação continua valendo
		long alvoDeA = 191;
		PostgresDeAlvo.criarNoCliente1(alvoDeA);
		var deA = pedirFora("PUT", "/api/usuarios/" + alvoDeA, tokenDoDonoDaEquipe(), "{\"permissoes\":{\"atendimento_config\":\"editar\"}}");
		assertThat(status(deA)).isEqualTo(200);
	}

	/** Usuários sem funções, um em B e um em A, para a equipe mexer. */
	private static final class PostgresDeAlvo {

		static void criar(long id) {
			br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(2,
					"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id
							+ ", 'alvo.b', 'Alvo', 'x', false, now(), now())");
		}

		static void criarNoCliente1(long id) {
			br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(1,
					"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id
							+ ", 'alvo.a', 'Alvo', 'x', false, now(), now())");
		}
	}
}
