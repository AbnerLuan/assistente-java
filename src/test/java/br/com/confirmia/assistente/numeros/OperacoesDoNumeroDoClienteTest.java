package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAP.13 (spec P, P2, D8): para um usuário de cliente que não é o da instalação, mesmo com {@code numeros} editar, apagar, ligar/desligar (PATCH), desconectar e ressincronizar o
 * webhook do número dão {@code 403 {"detail": "master"}} sem tocar a Evolution falsa; conectar-novo, qr, status e reconectar seguem como estão (com o portão da C1); para o cliente da
 * instalação nada muda. A Evolution é a falsa do loopback, que registra cada pedido.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class OperacoesDoNumeroDoClienteTest extends NumerosComEvolution {

	private static final long B = 2;
	private static final long NUMERO_DE_B = 301;
	private static final long NUMERO_DE_A = 401;

	private long usuarioDeB;
	private long usuarioDeA;

	@BeforeEach
	void semear() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (" + B + ", 'B')");
		banco.semearComoDono(B,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('b@exemplo.com.br', 'B', 'x', false, now(), now())");
		banco.semearComoDono(B,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) SELECT id, 'numeros', 'editar' FROM painel_usuario WHERE login = 'b@exemplo.com.br'");
		banco.semearComoDono(B, "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B
				+ ", 'atend-c2-1', 'B1', false, true, 'conectado', now())");
		banco.semearComoDono(B,
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')");
		// um usuário da instalação (cliente 1) com numeros editar, de controle
		banco.semearComoDono(1,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('a@exemplo.com.br', 'A', 'x', false, now(), now())");
		banco.semearComoDono(1,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) SELECT id, 'numeros', 'editar' FROM painel_usuario WHERE login = 'a@exemplo.com.br'");
		banco.semearComoDono(1, "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_A
				+ ", 'atend-a-2', 'A2', false, true, 'conectado', now())");
		usuarioDeB = idDo("b@exemplo.com.br");
		usuarioDeA = idDo("a@exemplo.com.br");
		evo.instancia("atend-c2-1", "open", "5500000000301@s.whatsapp.net");
		evo.instancia("atend-a-2", "open", "5500000000401@s.whatsapp.net");
	}

	private static long idDo(String login) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT id FROM painel_usuario WHERE login = '" + login + "'")) {
			rs.next();
			return rs.getLong(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private MvcResult pedir(String metodo, String url, String token, String corpo) {
		return ForaDoContexto.chamar(() -> {
			var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url).header("Authorization", "Bearer " + token);
			if (corpo != null) {
				b.contentType(MediaType.APPLICATION_JSON).content(corpo);
			}
			return chamar(b);
		});
	}

	private long numerosDe(long cliente) {
		return Long.parseLong(consulta("SELECT count(*) FROM numero WHERE tenant_id = " + cliente));
	}

	private static String consulta(String sql) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private void exigeMaster(MvcResult r, String quem) {
		assertThat(status(r)).as(quem + " " + texto(r)).isEqualTo(403);
		assertThat(corpo(r).get("detail").asString()).as(quem).isEqualTo("master");
	}

	// --- as quatro operações da equipe ---

	@Test
	void cap13_delete_patch_desconectar_e_sincronizar_webhook_dao_403_master_sem_chamar_a_evolution() {
		String token = tokenDoUsuario(usuarioDeB);
		long antes = numerosDe(B);
		exigeMaster(pedir("DELETE", "/api/numeros/" + NUMERO_DE_B, token, null), "DELETE");
		exigeMaster(pedir("PATCH", "/api/numeros/" + NUMERO_DE_B, token, "{\"apelido\":\"mudou\"}"), "PATCH apelido");
		exigeMaster(pedir("PATCH", "/api/numeros/" + NUMERO_DE_B, token, "{\"ativo\":false}"), "PATCH ativo");
		exigeMaster(pedir("POST", "/api/numeros/" + NUMERO_DE_B + "/desconectar", token, null), "desconectar");
		exigeMaster(pedir("POST", "/api/numeros/" + NUMERO_DE_B + "/sincronizar-webhook", token, null), "sincronizar-webhook");
		assertThat(evo.pedidos()).as("nenhum pedido à Evolution falsa").isEmpty();
		assertThat(numerosDe(B)).isEqualTo(antes);
		assertThat(consulta("SELECT apelido || '/' || ativo || '/' || status FROM numero WHERE id = " + NUMERO_DE_B)).isEqualTo("B1/true/conectado");
	}

	@Test
	void cap13_o_403_master_vem_antes_do_corpo_do_id_e_do_numero_existir() {
		String token = tokenDoUsuario(usuarioDeB);
		exigeMaster(pedir("PATCH", "/api/numeros/" + NUMERO_DE_B, token, "nao e json"), "PATCH corpo ruim");
		exigeMaster(pedir("PATCH", "/api/numeros/" + NUMERO_DE_B, token, "{\"ativo\":\"talvez\"}"), "PATCH tipo errado");
		exigeMaster(pedir("DELETE", "/api/numeros/9999999", token, null), "DELETE de id que não existe");
		exigeMaster(pedir("DELETE", "/api/numeros/" + NUMERO_DE_A, token, null), "DELETE de número de A");
		exigeMaster(pedir("POST", "/api/numeros/" + NUMERO_DE_A + "/desconectar", token, null), "desconectar número de A");
		exigeMaster(pedir("POST", "/api/numeros/abc/sincronizar-webhook", token, null), "id inválido");
		assertThat(evo.pedidos()).isEmpty();
		assertThat(consulta("SELECT count(*) FROM numero WHERE id = " + NUMERO_DE_A)).isEqualTo("1");
	}

	@Test
	void cap13_sem_token_da_401_e_sem_numeros_editar_o_403_e_da_funcao() {
		assertThat(status(pedir("DELETE", "/api/numeros/" + NUMERO_DE_B, "x.y.z", null))).isEqualTo(401);
		PostgresDeTeste.compartilhado().semearComoDono(B,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('c@exemplo.com.br', 'C', 'x', false, now(), now())",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) SELECT id, 'numeros', 'ver' FROM painel_usuario WHERE login = 'c@exemplo.com.br'");
		var r = pedir("DELETE", "/api/numeros/" + NUMERO_DE_B, tokenDoUsuario(idDo("c@exemplo.com.br")), null);
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("numeros");
	}

	// --- as que continuam ---

	@Test
	void cap13_qr_status_e_reconectar_seguem_funcionando_para_o_cliente() {
		String token = tokenDoUsuario(usuarioDeB);
		var status = pedir("GET", "/api/numeros/" + NUMERO_DE_B + "/status", token, null);
		assertThat(status(status)).as(texto(status)).isEqualTo(200);
		// fora do ar na Evolution falsa: o QR e o reconectar passam pelo portão e falam com ela
		evo.instancia("atend-c2-1", "close", "5500000000301@s.whatsapp.net");
		var qr = pedir("GET", "/api/numeros/" + NUMERO_DE_B + "/qr", token, null);
		assertThat(status(qr)).as(texto(qr)).isEqualTo(200);
		var reconectar = pedir("POST", "/api/numeros/" + NUMERO_DE_B + "/reconectar", token, null);
		assertThat(status(reconectar)).as(texto(reconectar)).isEqualTo(200);
		assertThat(evo.pedidos()).isNotEmpty();
		assertThat(evo.pedidos()).noneMatch(p -> p.caminho().startsWith("/instance/delete/") || p.caminho().startsWith("/instance/logout/"));
	}

	@Test
	void cap13_conectar_novo_funciona_com_o_portao_da_c1_e_a_lista_vem_so_com_os_dele() {
		String token = tokenDoUsuario(usuarioDeB);
		// o limite padrão de números já está usado (o 301): zero a mais, 403 do portão (spec O, O7), sem tocar a Evolution
		var cheio = pedir("POST", "/api/numeros/conectar-novo", token, "{\"instancia\":\"atend-c2-2\",\"apelido\":\"B2\"}");
		assertThat(status(cheio)).as(texto(cheio)).isEqualTo(403);
		assertThat(corpo(cheio).get("detail").asString()).isEqualTo("limite_de_numeros");
		PostgresDeTeste.compartilhado().semearComoDono(B, "DELETE FROM numero WHERE id = " + NUMERO_DE_B);
		evo.zerar();
		var r = pedir("POST", "/api/numeros/conectar-novo", token, "{\"instancia\":\"atend-c2-2\",\"apelido\":\"B2\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var lista = pedir("GET", "/api/numeros", token, null);
		assertThat(status(lista)).isEqualTo(200);
		assertThat(texto(lista)).contains("atend-c2-2").doesNotContain("atend-a-2");
	}

	@Test
	void cap13_conectar_novo_sem_o_termo_aceito_da_409_aceite_pendente() {
		PostgresDeTeste.compartilhado().semearComoDono(B, "DELETE FROM numero WHERE id = " + NUMERO_DE_B, "DELETE FROM aceite");
		evo.zerar();
		var r = pedir("POST", "/api/numeros/conectar-novo", tokenDoUsuario(usuarioDeB), "{\"instancia\":\"atend-c2-2\",\"apelido\":\"B2\"}");
		assertThat(status(r)).isEqualTo(409);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("aceite_pendente");
		assertThat(evo.pedidos()).isEmpty();
	}

	// --- a instalação não muda ---

	@Test
	void cap13_o_usuario_da_instalacao_continua_apagando_desligando_e_ressincronizando() {
		String token = tokenDoUsuario(usuarioDeA);
		var patch = pedir("PATCH", "/api/numeros/" + NUMERO_DE_A, token, "{\"apelido\":\"A renomeado\"}");
		assertThat(status(patch)).as(texto(patch)).isEqualTo(200);
		var sync = pedir("POST", "/api/numeros/" + NUMERO_DE_A + "/sincronizar-webhook", token, null);
		assertThat(status(sync)).as(texto(sync)).isEqualTo(200);
		var desconectar = pedir("POST", "/api/numeros/" + NUMERO_DE_A + "/desconectar", token, null);
		assertThat(status(desconectar)).as(texto(desconectar)).isEqualTo(200);
		var delete = pedir("DELETE", "/api/numeros/" + NUMERO_DE_A, token, null);
		assertThat(status(delete)).as(texto(delete)).isIn(200, 204);
		assertThat(consulta("SELECT count(*) FROM numero WHERE id = " + NUMERO_DE_A)).isEqualTo("0");
	}

	@Test
	void cap13_o_dono_do_painel_e_a_equipe_em_acesso_continuam_podendo_nas_quatro() {
		var dono = pedir("PATCH", "/api/numeros/" + NUMERO_DE_A, tokenDoDono(), "{\"apelido\":\"dono\"}");
		assertThat(status(dono)).as(texto(dono)).isEqualTo(200);
		// a sessão de acesso (editar) da equipe a B é do "dono" da sessão: o PATCH, que é operação da equipe, passa
		var acesso = pedir("POST", "/api/equipe/clientes/" + B + "/acesso", tokenDoDonoDaEquipeLocal(),
				"{\"modo\":\"editar\",\"motivo\":\"remover o numero a pedido do cliente\"}");
		assertThat(status(acesso)).as(texto(acesso)).isEqualTo(201);
		String tokenDeAcesso = corpo(acesso).get("token").asString();
		var patch = pedir("PATCH", "/api/numeros/" + NUMERO_DE_B, tokenDeAcesso, "{\"apelido\":\"pela equipe\"}");
		assertThat(status(patch)).as(texto(patch)).isEqualTo(200);
		assertThat(consulta("SELECT apelido FROM numero WHERE id = " + NUMERO_DE_B)).isEqualTo("pela equipe");
	}

	private String tokenDoDonoDaEquipeLocal() {
		return assinar(CABECALHO,
				"{\"sub\":\"e:1\",\"v\":1,\"iat\":" + relogio.instant().getEpochSecond() + ",\"exp\":" + expiraEm(java.time.Duration.ofHours(1)) + "}",
				SEGREDO);
	}

	@Test
	void cap13_as_quatro_rotas_estao_no_conjunto_so_da_equipe_e_nenhuma_das_que_continuam() {
		var catalogo = br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes.SO_EQUIPE_FORA_DA_INSTALACAO.stream().map(Object::toString).toList();
		assertThat(catalogo).hasSize(4);
		for (String rota : List.of("conectar-novo", "/qr", "/status", "/reconectar")) {
			assertThat(catalogo).noneMatch(r -> r.contains(rota));
		}
	}
}
