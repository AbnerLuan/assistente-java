package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec C, C1, D14, CAC.6: o número de um cliente que não é o da instalação precisa começar por {@code atend-c<id>-} (422), respeitar o limite da função "Números de WhatsApp"
 * (spec O, O7: 403 limite_de_numeros) e ter o termo de risco aceito (409 aceite_pendente), tudo antes de tocar a Evolution falsa; com tudo certo, o fluxo de hoje. O teto vale
 * também sob concorrência: N pedidos simultâneos com teto T terminam com exatamente T números ativos e o resto em 409 (a conferência e o INSERT ficam na mesma
 * transação, sob um lock por cliente).
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class NumeroDeClienteNovoTest extends NumerosComEvolution {

	private static final long B = 2;

	private long usuarioDeB;

	private void semearClienteB(Integer limiteDeNumeros, boolean termoAceito) {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (" + B + ", 'B')");
		banco.semearComoDono(B,
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('b@exemplo.com.br', 'B', 'x', false, now(), now())");
		banco.semearComoDono(B,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) SELECT id, 'numeros', 'editar' FROM painel_usuario WHERE login = 'b@exemplo.com.br'");
		if (limiteDeNumeros != null) {
			// Spec O, O7: o limite de números é o da função "Números de WhatsApp" (Acessos do cliente), gravado pela equipe; o teto antigo da F3b não vale mais
			try (var c = banco.comoSuperusuario().getConnection(); var s = c.createStatement()) {
				s.execute("INSERT INTO equipe.funcao_do_cliente (cliente_id, funcao, ligada, limite, motivo, feito_em) VALUES (" + B
						+ ", 'numeros_whatsapp', true, "
						+ limiteDeNumeros + ", 'Teste sintético', now())");
			}
			catch (java.sql.SQLException erro) {
				throw new IllegalStateException(erro);
			}
		}
		if (termoAceito) {
			banco.semearComoDono(B,
					"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')");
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

	private MvcResult comoB(String rota, String instancia) {
		return ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.post(rota).header("Authorization", "Bearer " + tokenDoUsuario(usuarioDeB))
				.contentType(MediaType.APPLICATION_JSON).content("{\"instancia\":\"" + instancia + "\",\"apelido\":\"B\"}")));
	}

	private long ativosDeB() {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM numero WHERE tenant_id = " + B + " AND ativo")) {
			rs.next();
			return rs.getLong(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private int criacoesNaEvolution() {
		return (int) evo.pedidos().stream().filter(p -> p.metodo().equals("POST") && p.caminho().contains("/instance/create")).count();
	}

	@Test
	void cac6_instancia_sem_o_prefixo_do_cliente_da_422_sem_chamar_a_evolution() {
		semearClienteB(null, true);
		for (String rota : List.of("/api/numeros/conectar-novo", "/api/numeros")) {
			for (String instancia : List.of("atend-b", "atend-c3-1", "atend-c2", "atend-c22-1", "c2-1", "atend-C2-1")) {
				var r = comoB(rota, instancia);
				assertThat(status(r)).as(rota + " " + instancia + " " + texto(r)).isEqualTo(422);
				if (instancia.startsWith("atend-") && instancia.equals(instancia.toLowerCase())) {
					assertThat(texto(r)).contains("atend-c2-");
				}
			}
		}
		assertThat(evo.pedidos()).isEmpty();
		assertThat(ativosDeB()).isZero();
	}

	@Test
	void cac6_sem_o_termo_de_risco_aceito_da_409_aceite_pendente_antes_da_evolution() {
		semearClienteB(null, false);
		for (String rota : List.of("/api/numeros/conectar-novo", "/api/numeros")) {
			var r = comoB(rota, "atend-c2-1");
			assertThat(status(r)).as(rota).isEqualTo(409);
			assertThat(corpo(r).get("detail").asString()).isEqualTo("aceite_pendente");
		}
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void cac6_com_tudo_certo_conecta_o_primeiro_e_o_segundo_da_403_limite_de_numeros_sem_tocar_a_evolution() {
		semearClienteB(null, true);
		var r = comoB("/api/numeros/conectar-novo", "atend-c2-1");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(criacoesNaEvolution()).isEqualTo(1);
		assertThat(ativosDeB()).isEqualTo(1);
		evo.zerar();
		for (String rota : List.of("/api/numeros/conectar-novo", "/api/numeros")) {
			var segundo = comoB(rota, "atend-c2-2");
			assertThat(status(segundo)).as(rota).isEqualTo(403);
			assertThat(corpo(segundo).get("detail").asString()).isEqualTo("limite_de_numeros");
		}
		assertThat(evo.pedidos()).isEmpty();
		assertThat(ativosDeB()).isEqualTo(1);
	}

	@Test
	void cliente_sem_linha_na_funcao_de_numeros_vale_o_padrao_de_um_e_nao_sem_limite() {
		semearClienteB(null, true);
		assertThat(status(comoB("/api/numeros", "atend-c2-1"))).isEqualTo(201);
		var segundo = comoB("/api/numeros", "atend-c2-2");
		assertThat(status(segundo)).isEqualTo(403);
		assertThat(corpo(segundo).get("detail").asString()).isEqualTo("limite_de_numeros");
		assertThat(ativosDeB()).isEqualTo(1);
	}

	@Test
	void reativar_pelo_patch_sem_o_termo_de_risco_aceito_da_409_aceite_pendente() {
		semearClienteB(5, false);
		PostgresDeTeste.compartilhado().semearComoDono(B,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (301, 'atend-c2-1', 'B', false, false, 'desconhecido', now())");
		// Spec P, P2, D8: o PATCH do número é da equipe; o usuário do cliente recebe 403 "master" e o portão da C1 vale para a sessão de acesso da equipe
		var doCliente = MockMvcRequestBuilders.patch("/api/numeros/301").header("Authorization", "Bearer " + tokenDoUsuario(usuarioDeB))
				.contentType(MediaType.APPLICATION_JSON).content("{\"ativo\":true}");
		var recusado = ForaDoContexto.chamar(() -> chamar(doCliente));
		assertThat(status(recusado)).as(texto(recusado)).isEqualTo(403);
		assertThat(corpo(recusado).get("detail").asString()).isEqualTo("master");
		var r = pelaEquipeEmB("{\"ativo\":true}");
		assertThat(status(r)).as(texto(r)).isEqualTo(409);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("aceite_pendente");
		assertThat(ativosDeB()).isZero();
		PostgresDeTeste.compartilhado().semearComoDono(B,
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '2', 'x', now(), 'manual')");
		var de_novo = pelaEquipeEmB("{\"ativo\":true}");
		assertThat(status(de_novo)).as(texto(de_novo)).isEqualTo(200);
		assertThat(ativosDeB()).isEqualTo(1);
	}

	private MvcResult pelaEquipeEmB(String corpoDoPatch) {
		return ForaDoContexto.chamar(() -> {
			String membro = assinar(CABECALHO,
					"{\"sub\":\"e:1\",\"v\":1,\"iat\":" + relogio.instant().getEpochSecond() + ",\"exp\":" + expiraEm(java.time.Duration.ofHours(1)) + "}",
					SEGREDO);
			var acesso = chamar(MockMvcRequestBuilders.post("/api/equipe/clientes/" + B + "/acesso").header("Authorization", "Bearer " + membro)
					.contentType(MediaType.APPLICATION_JSON).content("{\"modo\":\"editar\",\"motivo\":\"ajuste do numero a pedido do cliente\"}"));
			String token = corpo(acesso).get("token").asString();
			return chamar(MockMvcRequestBuilders.patch("/api/numeros/301").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
					.content(corpoDoPatch));
		});
	}

	@Test
	void o_cliente_da_instalacao_nao_cria_instancia_no_espaco_de_nome_dos_clientes() {
		for (String rota : List.of("/api/numeros", "/api/numeros/conectar-novo")) {
			var r = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.post(rota).header("Authorization", "Bearer " + tokenDoDono())
					.contentType(MediaType.APPLICATION_JSON).content("{\"instancia\":\"atend-c7-x\",\"apelido\":\"X\"}")));
			assertThat(status(r)).as(rota + " " + texto(r)).isEqualTo(422);
		}
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void cac6_o_cliente_da_instalacao_nao_muda_nada() {
		// sem prefixo c<id>, sem limite e sem termo: o cadastro de hoje
		for (String instancia : List.of("atend-x1", "atend-x2", "atend-x3")) {
			var r = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.post("/api/numeros").header("Authorization", "Bearer " + tokenDoDono())
					.contentType(MediaType.APPLICATION_JSON).content("{\"instancia\":\"" + instancia + "\",\"apelido\":\"X\"}")));
			assertThat(status(r)).as(texto(r)).isEqualTo(201);
		}
	}

	@Test
	void o_teto_vale_sob_concorrencia_conectar_novo_termina_com_exatamente_t_ativos() throws Exception {
		concorrencia("/api/numeros/conectar-novo", 3, 10);
		// as instâncias dos que perderam foram desfeitas na Evolution (só as T ficam)
		assertThat(evo.instancias()).hasSize(3);
	}

	@Test
	void o_teto_vale_sob_concorrencia_cadastro_termina_com_exatamente_t_ativos() throws Exception {
		concorrencia("/api/numeros", 2, 8);
	}

	private void concorrencia(String rota, int teto, int pedidos) throws Exception {
		semearClienteB(teto, true);
		var largada = new CountDownLatch(1);
		var status = new ArrayList<Integer>();
		try (var executor = Executors.newFixedThreadPool(pedidos)) {
			var futuros = new ArrayList<java.util.concurrent.Future<Integer>>();
			for (int i = 1; i <= pedidos; i++) {
				String instancia = "atend-c2-" + i;
				Callable<Integer> tarefa = () -> {
					largada.await();
					return status(comoB(rota, instancia));
				};
				futuros.add(executor.submit(tarefa));
			}
			largada.countDown();
			for (var f : futuros) {
				status.add(f.get());
			}
		}
		assertThat(status.stream().filter(s -> s == 201).count()).as(status.toString()).isEqualTo(teto);
		assertThat(status.stream().filter(s -> s == 403).count()).as(status.toString()).isEqualTo(pedidos - teto);
		assertThat(ativosDeB()).isEqualTo(teto);
	}
}
