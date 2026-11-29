package br.com.confirmia.assistente.numeros;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** Base dos testes do portão do número com o termo de conexão (spec W, W4): o cliente B, com o direito de cadastrar número, aceita (ou não) uma versão do termo e tenta conectar. */
abstract class BaseDoPortaoDoTermo extends NumerosComEvolution {

	private static final long B = 2;
	private long usuarioDeB;

	protected void semearClienteB(String... versoesAceitas) {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (" + B + ", 'B')");
		banco.semearComoDono(B,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('b@exemplo.com.br', 'B', 'x', false, now(), now())");
		banco.semearComoDono(B,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) SELECT id, 'numeros', 'editar' FROM painel_usuario WHERE login = 'b@exemplo.com.br'");
		for (String versao : versoesAceitas) {
			banco.semearComoDono(B, "INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '" + versao
					+ "', 'x', now(), 'manual')");
		}
		try (var c = banco.comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT id FROM painel_usuario WHERE tenant_id = " + B)) {
			rs.next();
			usuarioDeB = rs.getLong(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	protected MvcResult conectarComoB() {
		return ForaDoContexto
				.chamar(() -> chamar(MockMvcRequestBuilders.post("/api/numeros/conectar-novo").header("Authorization", "Bearer " + tokenDoUsuario(usuarioDeB))
						.contentType(MediaType.APPLICATION_JSON).content("{\"instancia\":\"atend-c2-1\",\"apelido\":\"B\"}")));
	}

	protected int criacoesNaEvolution() {
		return (int) evo.pedidos().stream().filter(p -> p.metodo().equals("POST") && p.caminho().contains("/instance/create")).count();
	}
}
