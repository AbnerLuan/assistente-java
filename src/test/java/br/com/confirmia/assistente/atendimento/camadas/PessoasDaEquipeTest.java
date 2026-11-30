package br.com.confirmia.assistente.atendimento.camadas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.BaseDaConta;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * Spec U5, U24 (CAU5.24.x), integração com o PostgreSQL de teste: a tela Pessoas cria, desativa, reativa e redefine a senha de membros da equipe, só pelo dono; a senha provisória
 * sai só na resposta e nunca fica gravada em claro; o login é único entre membros e usuários de painel.
 */
@Timeout(300)
class PessoasDaEquipeTest extends BaseDaConta {

	private static final String MEMBROS = "/api/equipe/membros";

	private MvcResult dono(String metodo, String url, Object... corpo) {
		return enviar(metodo, url, tokenDaEquipe(), corpo.length == 0 ? null : json(corpo));
	}

	private JsonNode ok(MvcResult r, int esperado) {
		assertThat(status(r)).as(texto(r)).isEqualTo(esperado);
		return corpo(r);
	}

	private String tokenDe(long id) {
		return tokenDe(id, 1);
	}

	private String tokenDe(long id, long versao) {
		long agora = relogio.instant().getEpochSecond();
		return assinar(CABECALHO, "{\"sub\":\"e:" + id + "\",\"v\":" + versao + ",\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
	}

	@Test
	void cau5_24_2_o_dono_cria_o_membro_com_senha_provisoria_que_so_existe_na_resposta() {
		var criado = ok(dono("POST", MEMBROS, "login", "  Ana.Souza ", "nome", " Ana Souza "), 201);
		assertThat(criado.path("login").asString()).as("normalizado").isEqualTo("ana.souza");
		assertThat(criado.path("nome").asString()).isEqualTo("Ana Souza");
		assertThat(criado.path("papel").asString()).isEqualTo("equipe");
		assertThat(criado.path("ativo").asBoolean()).isTrue();
		assertThat(criado.path("trocar_senha").asBoolean()).isTrue();
		String senha = criado.path("senha_provisoria").asString();
		assertThat(senha).hasSize(16).isNotEqualTo(senha.toLowerCase());
		String hash = escalarNaCamada(String.class, "SELECT senha_hash FROM equipe.membro WHERE login = 'ana.souza'");
		assertThat(hash).doesNotContain(senha);
		// a listagem nunca leva a senha nem o hash
		var lista = ok(dono("GET", MEMBROS + "/todos"), 200);
		assertThat(lista.toString()).doesNotContain(senha).doesNotContain("senha_hash").doesNotContain("senha_provisoria");
		assertThat(lista.get(0).path("papel").asString()).as("o dono primeiro").isEqualTo("dono");
		assertThat(lista.size()).isEqualTo(2);
	}

	@Test
	void cau5_24_3_login_invalido_nome_vazio_e_login_repetido_sao_recusados() {
		assertThat(status(dono("POST", MEMBROS, "login", "a b", "nome", "X"))).isEqualTo(422);
		assertThat(status(dono("POST", MEMBROS, "login", "ab", "nome", "X"))).isEqualTo(422);
		assertThat(status(dono("POST", MEMBROS, "login", "ana.souza", "nome", "  "))).isEqualTo(422);
		ok(dono("POST", MEMBROS, "login", "ana.souza", "nome", "Ana"), 201);
		var repetido = dono("POST", MEMBROS, "login", "ANA.SOUZA", "nome", "Outra Ana");
		assertThat(status(repetido)).isEqualTo(409);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.membro")).isEqualTo(2L);
	}

	@Test
	void cau5_24_3_login_de_usuario_de_painel_tambem_e_recusado_pelo_gatilho() {
		PostgresDeTeste.compartilhado().semearComoDono(1,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('gestora.x', 'Gestora', 'x', false, now(), now())");
		assertThat(status(dono("POST", MEMBROS, "login", "gestora.x", "nome", "Outra"))).isEqualTo(409);
	}

	@Test
	void cau5_24_4_desativar_derruba_a_sessao_reativar_volta_e_o_dono_nunca_se_desativa() {
		long id = ok(dono("POST", MEMBROS, "login", "ju.u5", "nome", "Ju"), 201).path("id").asLong();
		long versao = escalarNaCamada(Long.class, "SELECT versao_sessao FROM equipe.membro WHERE id = " + id);
		assertThat(status(enviar("GET", "/api/equipe/tema", tokenDe(id, versao), (String) null))).as("ativo e na versão certa passa").isEqualTo(200);
		var inativo = ok(dono("PUT", MEMBROS + "/" + id + "/ativo", "ativo", false), 200);
		assertThat(inativo.path("ativo").asBoolean()).isFalse();
		long atual = escalarNaCamada(Long.class, "SELECT versao_sessao FROM equipe.membro WHERE id = " + id);
		assertThat(atual).isGreaterThan(versao);
		// o token da versão atual também cai: é o ativo (e não só a versão) que derruba a sessão
		assertThat(status(enviar("GET", "/api/equipe/tema", tokenDe(id, atual), (String) null))).isEqualTo(401);
		assertThat(status(enviar("GET", "/api/equipe/tema", tokenDe(id, versao), (String) null))).isEqualTo(401);
		assertThat(ok(dono("GET", MEMBROS + "/todos"), 200).toString()).contains("ju.u5");
		assertThat(ok(dono("PUT", MEMBROS + "/" + id + "/ativo", "ativo", true), 200).path("ativo").asBoolean()).isTrue();
		long idDoDono = escalarNaCamada(Long.class, "SELECT id FROM equipe.membro WHERE papel = 'dono'");
		assertThat(status(dono("PUT", MEMBROS + "/" + idDoDono + "/ativo", "ativo", false))).isEqualTo(422);
		assertThat(escalarNaCamada(Boolean.class, "SELECT ativo FROM equipe.membro WHERE id = " + idDoDono)).isTrue();
		assertThat(status(dono("PUT", MEMBROS + "/" + id + "/ativo", "ativo", "nao"))).isEqualTo(422);
		assertThat(status(dono("PUT", MEMBROS + "/999999/ativo", "ativo", false))).isEqualTo(404);
	}

	@Test
	void cau5_24_5_redefinir_gera_nova_senha_provisoria_derruba_sessoes_e_nunca_vale_para_o_dono_nem_inativo() {
		var criado = ok(dono("POST", MEMBROS, "login", "bia.u5", "nome", "Bia"), 201);
		long id = criado.path("id").asLong();
		String hashAntes = escalarNaCamada(String.class, "SELECT senha_hash FROM equipe.membro WHERE id = " + id);
		long versao = escalarNaCamada(Long.class, "SELECT versao_sessao FROM equipe.membro WHERE id = " + id);
		naCamada(j -> j.sql("UPDATE equipe.membro SET trocar_senha = FALSE WHERE id = " + id).update());
		var nova = ok(dono("POST", MEMBROS + "/" + id + "/senha"), 200);
		assertThat(nova.path("senha_provisoria").asString()).hasSize(16).isNotEqualTo(criado.path("senha_provisoria").asString());
		assertThat(escalarNaCamada(String.class, "SELECT senha_hash FROM equipe.membro WHERE id = " + id)).isNotEqualTo(hashAntes);
		assertThat(escalarNaCamada(Boolean.class, "SELECT trocar_senha FROM equipe.membro WHERE id = " + id)).isTrue();
		assertThat(escalarNaCamada(Long.class, "SELECT versao_sessao FROM equipe.membro WHERE id = " + id)).isGreaterThan(versao);
		long idDoDono = escalarNaCamada(Long.class, "SELECT id FROM equipe.membro WHERE papel = 'dono'");
		assertThat(status(dono("POST", MEMBROS + "/" + idDoDono + "/senha"))).isEqualTo(422);
		ok(dono("PUT", MEMBROS + "/" + id + "/ativo", "ativo", false), 200);
		assertThat(status(dono("POST", MEMBROS + "/" + id + "/senha"))).isEqualTo(422);
		assertThat(status(dono("POST", MEMBROS + "/999999/senha"))).isEqualTo(404);
	}

	@Test
	void cau5_24_6_so_o_dono_mexe_membro_e_cliente_recebem_403() {
		long id = ok(dono("POST", MEMBROS, "login", "caio.u5", "nome", "Caio"), 201).path("id").asLong();
		String tokenDoCaio = tokenDe(id);
		var r = enviar("POST", MEMBROS, tokenDoCaio, json("login", "intruso", "nome", "X"));
		assertThat(status(r)).isEqualTo(403);
		assertThat(detalhe(r)).isEqualTo("administrador");
		for (String[] chamada : new String[][]{{"GET", MEMBROS + "/todos"}, {"PUT", MEMBROS + "/" + id + "/ativo"}, {"POST", MEMBROS + "/" + id + "/senha"}}) {
			var recusa = enviar(chamada[0], chamada[1], tokenDoCaio, chamada[0].equals("PUT") ? json("ativo", false) : (String) null);
			assertThat(status(recusa)).as(chamada[1]).isEqualTo(403);
			assertThat(detalhe(recusa)).isEqualTo("administrador");
		}
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.membro")).isEqualTo(2L);
		assertThat(status(enviar("POST", MEMBROS, (String) null, json("login", "sem.token", "nome", "X")))).isEqualTo(401);
	}

	@Test
	void cau5_24_6_sessao_de_usuario_de_cliente_recebe_403_master_nas_quatro_rotas() {
		var cliente = criarCliente("Clinica Pessoas", "pessoas@example.com");
		liberarDaTrocaDeSenha(cliente);
		String token = tokenDoUsuarioNoCliente(cliente.usuarioId());
		long id = ok(dono("POST", MEMBROS, "login", "dan.u5", "nome", "Dan"), 201).path("id").asLong();
		for (String[] chamada : new String[][]{{"GET", MEMBROS + "/todos"}, {"POST", MEMBROS}, {"PUT", MEMBROS + "/" + id + "/ativo"},
				{"POST", MEMBROS + "/" + id + "/senha"}}) {
			String corpo = chamada[1].equals(MEMBROS) ? json("login", "x.y.z", "nome", "X") : chamada[0].equals("PUT") ? json("ativo", false) : null;
			var r = enviar(chamada[0], chamada[1], token, corpo);
			assertThat(status(r)).as(chamada[0] + " " + chamada[1]).isEqualTo(403);
			assertThat(detalhe(r)).isEqualTo("master");
		}
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.membro")).isEqualTo(2L);
	}
}
