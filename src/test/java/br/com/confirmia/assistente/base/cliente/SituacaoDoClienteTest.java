package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * A situação do cliente na resolução (spec F4, F4b, D14, CAF4.22): o usuário de um cliente {@code encerrado} não entra (o 401 de hoje, com o mesmo custo de scrypt e
 * contando no bloqueio) e o token dele não vale; o do cliente {@code suspenso} entra e continua; o acesso da equipe vale em qualquer situação. O resolvedor devolve o
 * cliente com a situação.
 */
class SituacaoDoClienteTest extends TesteDaEquipe {

	private static final String SENHA = "senha-sintetica-da-situacao";
	private static final AtomicInteger IPS = new AtomicInteger(10);
	private static String hash;

	@org.springframework.beans.factory.annotation.Autowired
	private ResolvedorDoCliente resolvedor;

	@BeforeEach
	void clientes() {
		if (hash == null) {
			hash = SenhaScrypt.gerarHash(SENHA);
		}
		// o bloqueio de login guarda estado em memória no contexto: cada teste num dia seu, e cada tentativa de um IP seu
		relogio.definir(br.com.confirmia.assistente.base.teste.RelogioDeTeste.INICIO.plusDays(4000 + IPS.getAndIncrement() * 2L));
		criarCliente(2, "Encerrado", "encerrado");
		criarCliente(3, "Suspenso", "suspenso");
		for (long cliente : new long[]{1, 2, 3}) {
			PostgresDeTeste.compartilhado().semearComoDono(cliente,
					"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ("
							+ (cliente * 100) + ", 'usuario" + cliente + "', 'U', '" + hash + "', false, now(), now())",
					"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + (cliente * 100) + ", 'conversas', 'ver')");
		}
	}

	private MvcResult entrar(String login, String senha, String ip) {
		String corpo = "{\"usuario\":\"" + login + "\",\"senha\":\"" + senha + "\"}";
		return ForaDoContexto.chamar(() -> mvc.perform(MockMvcRequestBuilders.request(HttpMethod.POST, "/api/auth/login").contentType("application/json")
				.content(corpo.getBytes(StandardCharsets.UTF_8)).with(r -> {
					r.setRemoteAddr(ip);
					return r;
				})).andReturn());
	}

	private static String ip() {
		return "203.0.113." + IPS.getAndIncrement();
	}

	@Test
	void o_resolvedor_devolve_o_cliente_com_a_situacao() {
		assertThat(resolvedor.doLogin("usuario1")).hasValueSatisfying(c -> {
			assertThat(c.id()).isEqualTo(new IdDoCliente(1));
			assertThat(c.situacao()).isEqualTo("ativo");
			assertThat(c.encerrado()).isFalse();
			assertThat(c.suspenso()).isFalse();
		});
		assertThat(resolvedor.doLogin("usuario2").orElseThrow().encerrado()).isTrue();
		assertThat(resolvedor.doUsuario(300).orElseThrow().suspenso()).isTrue();
		assertThat(resolvedor.doUsuario(404)).isEmpty();
		assertThat(resolvedor.doLogin("ninguem")).isEmpty();
	}

	@Test
	void caf4_22_usuario_de_cliente_encerrado_nao_entra_com_a_senha_certa_e_a_resposta_e_a_de_hoje() {
		var certo = entrar("usuario2", SENHA, ip());
		var errado = entrar("usuario2", "senha errada", ip());
		var inexistente = entrar("ninguem", SENHA, ip());
		assertThat(status(certo)).isEqualTo(401);
		assertThat(texto(certo)).isEqualTo("{\"detail\":\"Usuário ou senha errados\"}");
		assertThat(texto(errado)).isEqualTo(texto(certo));
		assertThat(texto(inexistente)).isEqualTo(texto(certo));
	}

	@Test
	void caf4_22_a_recusa_do_encerrado_conta_no_bloqueio_do_login() {
		String ip = ip();
		for (int i = 0; i < 5; i++) {
			assertThat(status(entrar("usuario2", SENHA, ip))).isEqualTo(401);
		}
		assertThat(status(entrar("usuario2", SENHA, ip))).as("a sexta tentativa esbarra no bloqueio").isEqualTo(429);
	}

	@Test
	void caf4_22_usuario_de_cliente_suspenso_e_de_ativo_entram() {
		assertThat(status(entrar("usuario3", SENHA, ip()))).isEqualTo(200);
		assertThat(status(entrar("usuario1", SENHA, ip()))).isEqualTo(200);
	}

	@Test
	void caf4_22_o_token_de_usuario_de_cliente_encerrado_da_401_e_o_de_suspenso_continua() {
		assertThat(status(obterFora("/api/eu", tokenDoUsuario(200)))).isEqualTo(401);
		assertThat(status(obterFora("/api/eu", tokenDoUsuario(300)))).isEqualTo(200);
		assertThat(status(obterFora("/api/eu", tokenDoUsuario(100)))).isEqualTo(200);
		// o cliente volta a ativo: o mesmo token volta a valer (nada foi gravado no token nem no usuário)
		comoSuperusuarioExecutar("UPDATE cliente SET situacao = 'ativo' WHERE id = 2");
		assertThat(status(obterFora("/api/eu", tokenDoUsuario(200)))).isEqualTo(200);
		comoSuperusuarioExecutar("UPDATE cliente SET situacao = 'encerrado' WHERE id = 3");
		assertThat(status(obterFora("/api/eu", tokenDoUsuario(300)))).isEqualTo(401);
	}

	@Test
	void caf4_22_a_equipe_acessa_cliente_suspenso_e_encerrado_e_o_dono_na_instalacao_segue() {
		for (long cliente : new long[]{2, 3}) {
			var r = abrirAcesso(tokenDoDonoDaEquipe(), cliente, "ver", null);
			assertThat(status(r)).isEqualTo(201);
			assertThat(status(obterFora("/api/usuarios", tokenDaResposta(r)))).as("cliente " + cliente).isEqualTo(200);
		}
		assertThat(status(obterFora("/api/usuarios", tokenDoDonoDaEquipe()))).isEqualTo(200);
	}
}
