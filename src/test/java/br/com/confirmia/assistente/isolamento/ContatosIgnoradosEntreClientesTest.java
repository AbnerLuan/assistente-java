package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * CAG3.4 (spec G, G3): um cliente não lê nem altera a lista de números que a IA não responde de outro. O cliente B chama cada rota com os ids de A (número e conversa) e recebe o mesmo 404 de um id que não
 * existe; a lista de A e as marcas de A não mudam; cada cliente tem a sua lista, mesmo com o mesmo contato.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true"})
class ContatosIgnoradosEntreClientesTest extends TesteDaEquipe {

	private static final Map<String, String> PERMISSOES = Map.of("atendimento_bloqueios", "editar", "atendimento_conversas", "editar");
	private static final long NUMERO_DE_A = 601;
	private static final long NUMERO_DE_B = 602;
	private static final long CONVERSA_DE_A = 701;
	private static final String CONTATO = "5542999990001";

	private String tokenA;
	private String tokenB;

	@BeforeEach
	void cenario() {
		criarCliente(2, "Cliente Sintetico B", "ativo");
		tokenA = usuario(1, 190, "gestao.a");
		tokenB = usuario(2, 290, "gestao.b");
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(1, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (" + NUMERO_DE_A + ", 'inst-g3-a', 'A', now())",
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (" + CONVERSA_DE_A
						+ ", "
						+ NUMERO_DE_A + ", '" + CONTATO + "@s.whatsapp.net', 'Contato de A', 'individual', 'MODULO', 'atendimento', true, now())",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + CONVERSA_DE_A + ", 'ia', now())");
		banco.semearComoDono(2, "INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (" + NUMERO_DE_B + ", 'inst-g3-b', 'B', now())");
	}

	private String usuario(long cliente, long id, String login) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login + "', 'x', false, now(), now())");
		PERMISSOES.forEach((funcao, nivel) -> comandos
				.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + funcao + "', '" + nivel + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	private String listaDeA() {
		return comoSuperusuario(
				"SELECT coalesce(string_agg(contato || '/' || coalesce(apelido, '-'), ',' ORDER BY contato), '') FROM contato_ignorado WHERE tenant_id = 1");
	}

	@Test
	void cag3_4_b_nao_le_nem_altera_a_lista_de_a_e_recebe_o_mesmo_404_de_um_numero_que_nao_existe() {
		assertThat(status(
				pedirFora("POST", "/api/atendimento/numeros/" + NUMERO_DE_A + "/ignorados", tokenA, "{\"contato\":\"" + CONTATO + "\",\"apelido\":\"Mae\"}")))
				.isEqualTo(201);
		String antes = listaDeA();
		assertThat(antes).isEqualTo(CONTATO + "/Mae");

		var verDeA = obterFora("/api/atendimento/numeros/" + NUMERO_DE_A + "/ignorados", tokenB);
		var verInexistente = obterFora("/api/atendimento/numeros/9999999/ignorados", tokenB);
		assertThat(status(verDeA)).isEqualTo(404);
		assertThat(texto(verDeA).replace(String.valueOf(NUMERO_DE_A), "{ID}")).isEqualTo(texto(verInexistente).replace("9999999", "{ID}"));
		assertThat(texto(verDeA)).doesNotContain(CONTATO).doesNotContain("Mae");

		var incluirEmA = pedirFora("POST", "/api/atendimento/numeros/" + NUMERO_DE_A + "/ignorados", tokenB, "{\"contato\":\"5511988887777\"}");
		assertThat(status(incluirEmA)).isEqualTo(404);
		var removerDeA = pedirFora("DELETE", "/api/atendimento/numeros/" + NUMERO_DE_A + "/ignorados/" + CONTATO, tokenB, null);
		assertThat(status(removerDeA)).isEqualTo(404);
		var configurarDeA = pedirFora("PUT", "/api/atendimento/conversas/" + CONVERSA_DE_A + "/configuracao", tokenB,
				"{\"ia_responde\":false,\"apelido\":\"Invasor\"}");
		var configurarInexistente = pedirFora("PUT", "/api/atendimento/conversas/9999999/configuracao", tokenB,
				"{\"ia_responde\":false,\"apelido\":\"Invasor\"}");
		assertThat(status(configurarDeA)).isEqualTo(404);
		assertThat(texto(configurarDeA).replace(String.valueOf(CONVERSA_DE_A), "{ID}")).isEqualTo(texto(configurarInexistente).replace("9999999", "{ID}"));

		assertThat(listaDeA()).as("a lista de A não mudou").isEqualTo(antes);
		assertThat(comoSuperusuario("SELECT apelido FROM conversa WHERE id = " + CONVERSA_DE_A)).as("nem o apelido da conversa de A").isEqualTo("Contato de A");
		assertThat(comoSuperusuario("SELECT count(*) FROM contato_ignorado WHERE tenant_id = 2")).as("nada caiu na lista de B").isEqualTo("0");
	}

	@Test
	void cag3_4_cada_cliente_tem_a_sua_lista_mesmo_com_o_mesmo_contato_e_a_lista_de_um_nao_aparece_na_do_outro() {
		pedirFora("POST", "/api/atendimento/numeros/" + NUMERO_DE_A + "/ignorados", tokenA, "{\"contato\":\"" + CONTATO + "\",\"apelido\":\"Mae de A\"}");
		assertThat(status(pedirFora("POST", "/api/atendimento/numeros/" + NUMERO_DE_B + "/ignorados", tokenB,
				"{\"contato\":\"" + CONTATO + "\",\"apelido\":\"Outro de B\"}")))
				.as("o mesmo contato, na lista do outro cliente, não é repetido").isEqualTo(201);

		var daLista = corpo(obterFora("/api/atendimento/numeros/" + NUMERO_DE_B + "/ignorados", tokenB));
		assertThat(daLista.size()).isEqualTo(1);
		assertThat(daLista.get(0).get("apelido").asString()).isEqualTo("Outro de B");
		assertThat(texto(obterFora("/api/atendimento/numeros/" + NUMERO_DE_B + "/ignorados", tokenB))).doesNotContain("Mae de A");
		var deA = corpo(obterFora("/api/atendimento/numeros/" + NUMERO_DE_A + "/ignorados", tokenA));
		assertThat(deA.size()).isEqualTo(1);
		assertThat(deA.get(0).get("apelido").asString()).isEqualTo("Mae de A");

		// B remove o dele; o de A fica
		assertThat(status(pedirFora("DELETE", "/api/atendimento/numeros/" + NUMERO_DE_B + "/ignorados/" + CONTATO, tokenB, null))).isEqualTo(200);
		assertThat(listaDeA()).isEqualTo(CONTATO + "/Mae de A");
	}

	@Test
	void cag3_4_o_banco_fecha_a_linha_de_a_para_uma_conexao_de_b() {
		pedirFora("POST", "/api/atendimento/numeros/" + NUMERO_DE_A + "/ignorados", tokenA, "{\"contato\":\"" + CONTATO + "\"}");
		assertThat(comoSuperusuario("SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = 'public.contato_ignorado'::regclass"))
				.isEqualTo("t");
		assertThat(
				comoSuperusuario("SELECT count(*) FROM pg_policy WHERE polrelid = 'public.contato_ignorado'::regclass AND polname = 'isolamento_por_cliente'"))
				.isEqualTo("1");
	}
}
