package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * Spec C, C1, D15: o cliente {@code pendente} (ainda não liberado) só acessa as rotas livres; qualquer rota com função dá {@code 403 cliente_pendente}, mesmo com a
 * permissão semeada. Quando a equipe o libera ({@code ativo}) a mesma sessão passa.
 */
abstract class ClientePendenteBase extends TesteBase {

	private static final long B = 2;

	private long usuarioDeB;

	private void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome, situacao) VALUES (" + B + ", 'B', 'pendente')");
		banco.semearComoDono(B,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('b@exemplo.com.br', 'B', 'x', false, now(), now())");
		banco.semearComoDono(B,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) SELECT id, 'numeros', 'editar' FROM painel_usuario WHERE login = 'b@exemplo.com.br'");
		try (var c = banco.comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT id FROM painel_usuario WHERE tenant_id = " + B)) {
			rs.next();
			usuarioDeB = rs.getLong(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private int obter(String rota) {
		var pedido = MockMvcRequestBuilders.get(rota).header("Authorization", "Bearer " + tokenDoUsuario(usuarioDeB));
		return status(ForaDoContexto.chamar(() -> chamar(pedido)));
	}

	@Test
	void d15_pendente_so_acessa_rota_livre() {
		semearB();
		assertThat(obter("/api/opcoes")).as("rota livre").isEqualTo(200);
		assertThat(obter("/api/numeros")).as("rota com função").isEqualTo(403);
		PostgresDeTeste.compartilhado().semearComoDono(B, "UPDATE cliente SET situacao = 'ativo' WHERE id = " + B);
		assertThat(obter("/api/numeros")).as("liberado").isEqualTo(200);
	}
}
