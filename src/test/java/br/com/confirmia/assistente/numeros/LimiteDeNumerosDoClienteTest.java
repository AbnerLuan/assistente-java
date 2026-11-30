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

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec O, O7 (CAO7.1, CAO7.2, CAO7.4): o limite da função "Números de WhatsApp" (Acessos do cliente, padrão 1) é o que vale para criar número de um cliente que não é o da
 * instalação. Com limite 1 a rota de criar recusa com 403 {@code limite_de_numeros} (as duas: conectar-novo e o cadastro), antes de tocar a Evolution; com limite 2 o segundo
 * número entra; a equipe sobe o limite pela rota de Acessos. A conferência e o INSERT são uma seção só sob o lock do cliente (N pedidos simultâneos terminam com exatamente o limite).
 * O termo de conexão aceito uma vez pelo cliente vale para os números novos (o manifesto não exige novo aceite) e só vale para o cliente que o aceitou.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta"})
class LimiteDeNumerosDoClienteTest extends NumerosComEvolution {

	private static final long B = 2;
	private static final long C = 3;
	private static final long USUARIO_DE_B = 290;
	private static final long USUARIO_DE_C = 390;

	private void cliente(long id, long usuario, String login, boolean termoAceito) {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(id, "INSERT INTO cliente (id, nome) VALUES (" + id + ", '" + login + "')");
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + usuario + ", '" + login
				+ "@exemplo.com.br', '" + login + "', 'x', false, now(), now())");
		for (String funcao : CatalogoDePermissoes.funcoesDoPerfil("ATENDIMENTO")) {
			comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + usuario + ", '" + funcao + "', '"
					+ CatalogoDePermissoes.nivelMaximo(funcao) + "')");
		}
		banco.semearComoDono(id, comandos.toArray(String[]::new));
		if (termoAceito) {
			// a versão 1 do termo de risco: a vigente é a 2 e não exige novo aceite (manifesto), então o aceite antigo basta
			banco.semearComoDono(id,
					"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('termo-de-risco-da-conexao', '1', 'x', now(), 'manual')");
		}
	}

	private MvcResult comoCliente(long usuario, String rota, String instancia, String apelido) {
		return ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.post(rota).header("Authorization", "Bearer " + tokenDoUsuario(usuario))
				.contentType(MediaType.APPLICATION_JSON).content("{\"instancia\":\"" + instancia + "\",\"apelido\":\"" + apelido + "\"}")));
	}

	private String tokenDaEquipe() {
		return assinar(CABECALHO,
				"{\"sub\":\"e:1\",\"v\":1,\"iat\":" + relogio.instant().getEpochSecond() + ",\"exp\":" + expiraEm(java.time.Duration.ofHours(1)) + "}",
				SEGREDO);
	}

	private void equipeDaOLimite(long cliente, int limite) {
		var r = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.put("/api/equipe/clientes/" + cliente + "/acessos/numeros_whatsapp")
				.header("Authorization", "Bearer " + tokenDaEquipe()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"limite\":" + limite + ",\"motivo\":\"Combinado: o cliente tem mais de um WhatsApp\"}")));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	private long numerosDe(long cliente) {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM numero WHERE tenant_id = " + cliente)) {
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
	void cao7_1_com_o_limite_padrao_de_um_numero_a_rota_de_criar_recusa_com_403_sem_tocar_a_evolution() {
		cliente(B, USUARIO_DE_B, "b", true);
		var primeiro = comoCliente(USUARIO_DE_B, "/api/numeros/conectar-novo", "atend-c2-1", "Recepção");
		assertThat(status(primeiro)).as(texto(primeiro)).isEqualTo(201);
		evo.zerar();
		for (String rota : List.of("/api/numeros/conectar-novo", "/api/numeros")) {
			var segundo = comoCliente(USUARIO_DE_B, rota, "atend-c2-2", "Dra. Ana");
			assertThat(status(segundo)).as(rota + " " + texto(segundo)).isEqualTo(403);
			assertThat(corpo(segundo).get("detail").asString()).isEqualTo("limite_de_numeros");
		}
		assertThat(evo.pedidos()).isEmpty();
		assertThat(numerosDe(B)).isEqualTo(1);
		var painel = ForaDoContexto
				.chamar(() -> chamar(MockMvcRequestBuilders.get("/api/cliente/painel").header("Authorization", "Bearer " + tokenDoUsuario(USUARIO_DE_B))));
		assertThat(corpo(painel).get("numeros_limite").asInt()).as("o painel diz o limite para o botão sumir").isEqualTo(1);
	}

	@Test
	void cao7_2_com_o_limite_dois_o_segundo_numero_entra_e_o_terceiro_nao() {
		cliente(B, USUARIO_DE_B, "b", true);
		equipeDaOLimite(B, 2);
		for (int i = 1; i <= 2; i++) {
			var r = comoCliente(USUARIO_DE_B, "/api/numeros/conectar-novo", "atend-c2-" + i, i == 1 ? "Recepção" : "Dra. Ana");
			assertThat(status(r)).as(texto(r)).isEqualTo(201);
		}
		assertThat(numerosDe(B)).isEqualTo(2);
		var terceiro = comoCliente(USUARIO_DE_B, "/api/numeros/conectar-novo", "atend-c2-3", "Outro");
		assertThat(status(terceiro)).isEqualTo(403);
		var painel = ForaDoContexto
				.chamar(() -> chamar(MockMvcRequestBuilders.get("/api/cliente/painel").header("Authorization", "Bearer " + tokenDoUsuario(USUARIO_DE_B))));
		assertThat(corpo(painel).get("numeros_limite").asInt()).isEqualTo(2);
	}

	@Test
	void baixar_o_limite_nao_apaga_numero_mas_barra_os_novos() {
		cliente(B, USUARIO_DE_B, "b", true);
		equipeDaOLimite(B, 2);
		assertThat(status(comoCliente(USUARIO_DE_B, "/api/numeros", "atend-c2-1", "A"))).isEqualTo(201);
		assertThat(status(comoCliente(USUARIO_DE_B, "/api/numeros", "atend-c2-2", "B"))).isEqualTo(201);
		equipeDaOLimite(B, 1);
		assertThat(numerosDe(B)).isEqualTo(2);
		assertThat(status(comoCliente(USUARIO_DE_B, "/api/numeros", "atend-c2-3", "C"))).isEqualTo(403);
	}

	@Test
	void o_limite_de_um_cliente_nao_vale_para_o_outro() {
		cliente(B, USUARIO_DE_B, "b", true);
		cliente(C, USUARIO_DE_C, "c", true);
		equipeDaOLimite(B, 3);
		assertThat(status(comoCliente(USUARIO_DE_B, "/api/numeros", "atend-c2-1", "A"))).isEqualTo(201);
		assertThat(status(comoCliente(USUARIO_DE_B, "/api/numeros", "atend-c2-2", "B"))).isEqualTo(201);
		assertThat(status(comoCliente(USUARIO_DE_C, "/api/numeros", "atend-c3-1", "A"))).isEqualTo(201);
		var segundoDeC = comoCliente(USUARIO_DE_C, "/api/numeros", "atend-c3-2", "B");
		assertThat(status(segundoDeC)).as("C segue no limite padrão de 1").isEqualTo(403);
		// e C não cria número com o prefixo de B
		assertThat(status(comoCliente(USUARIO_DE_C, "/api/numeros", "atend-c2-9", "X"))).isEqualTo(422);
	}

	@Test
	void o_termo_de_conexao_aceito_uma_vez_vale_para_os_numeros_novos_so_do_cliente_que_aceitou() {
		cliente(B, USUARIO_DE_B, "b", true);
		cliente(C, USUARIO_DE_C, "c", false);
		equipeDaOLimite(B, 2);
		equipeDaOLimite(C, 2);
		// B aceitou a versão 1 uma vez; a vigente (2) não exige novo aceite: o segundo número não pede termo de novo
		assertThat(status(comoCliente(USUARIO_DE_B, "/api/numeros/conectar-novo", "atend-c2-1", "Recepção"))).isEqualTo(201);
		var segundoDeB = comoCliente(USUARIO_DE_B, "/api/numeros/conectar-novo", "atend-c2-2", "Dra. Ana");
		assertThat(status(segundoDeB)).as(texto(segundoDeB)).isEqualTo(201);
		// C nunca aceitou: o aceite de B não vale para ele
		var deC = comoCliente(USUARIO_DE_C, "/api/numeros/conectar-novo", "atend-c3-1", "Recepção");
		assertThat(status(deC)).isEqualTo(409);
		assertThat(corpo(deC).get("detail").asString()).isEqualTo("aceite_pendente");
		// cada número novo passa pelo QR: a resposta traz o QR do número criado
		assertThat(corpo(segundoDeB).has("qr")).isTrue();
	}

	@Test
	void o_limite_conta_so_os_numeros_ativos_e_a_reativacao_tambem_respeita_o_limite() {
		cliente(B, USUARIO_DE_B, "b", true);
		PostgresDeTeste.compartilhado().semearComoDono(B,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (301, 'atend-c2-1', 'B', false, false, 'desconhecido', now())");
		// um número inativo não ocupa a vaga: o número novo entra com o limite padrão de 1
		assertThat(status(comoCliente(USUARIO_DE_B, "/api/numeros", "atend-c2-2", "Novo"))).isEqualTo(201);
		// e reativar o antigo agora passaria do limite (a equipe, pela sessão de acesso)
		var r = ForaDoContexto.chamar(() -> {
			var acesso = chamar(MockMvcRequestBuilders.post("/api/equipe/clientes/" + B + "/acesso").header("Authorization", "Bearer " + tokenDaEquipe())
					.contentType(MediaType.APPLICATION_JSON).content("{\"modo\":\"editar\",\"motivo\":\"ajuste do numero a pedido do cliente\"}"));
			String doAcesso = corpo(acesso).get("token").asString();
			return chamar(MockMvcRequestBuilders.patch("/api/numeros/301").header("Authorization", "Bearer " + doAcesso).contentType(MediaType.APPLICATION_JSON)
					.content("{\"ativo\":true}"));
		});
		assertThat(status(r)).as(texto(r)).isEqualTo(403);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("limite_de_numeros");
	}

	@Test
	void cao7_1_dois_pedidos_ao_mesmo_tempo_nunca_passam_do_limite() throws Exception {
		cliente(B, USUARIO_DE_B, "b", true);
		equipeDaOLimite(B, 3);
		int pedidos = 10;
		var largada = new CountDownLatch(1);
		var status = new ArrayList<Integer>();
		try (var executor = Executors.newFixedThreadPool(pedidos)) {
			var futuros = new ArrayList<java.util.concurrent.Future<Integer>>();
			for (int i = 1; i <= pedidos; i++) {
				String instancia = "atend-c2-" + i;
				Callable<Integer> tarefa = () -> {
					largada.await();
					return status(comoCliente(USUARIO_DE_B, "/api/numeros/conectar-novo", instancia, "N" + instancia));
				};
				futuros.add(executor.submit(tarefa));
			}
			largada.countDown();
			for (var f : futuros) {
				status.add(f.get());
			}
		}
		assertThat(status.stream().filter(s -> s == 201).count()).as(status.toString()).isEqualTo(3);
		assertThat(status.stream().filter(s -> s == 403).count()).as(status.toString()).isEqualTo(pedidos - 3);
		assertThat(numerosDe(B)).isEqualTo(3);
		// as instâncias dos que perderam foram desfeitas na Evolution
		assertThat(evo.instancias()).hasSize(3);
		assertThat(criacoesNaEvolution()).isGreaterThanOrEqualTo(3);
	}

	@Test
	void o_usuario_do_cliente_nao_sobe_o_proprio_limite() {
		cliente(B, USUARIO_DE_B, "b", true);
		var r = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.put("/api/equipe/clientes/" + B + "/acessos/numeros_whatsapp")
				.header("Authorization", "Bearer " + tokenDoUsuario(USUARIO_DE_B)).contentType(MediaType.APPLICATION_JSON)
				.content("{\"limite\":50,\"motivo\":\"Eu mesmo quero mais numeros\"}")));
		assertThat(status(r)).isEqualTo(403);
		assertThat(status(comoCliente(USUARIO_DE_B, "/api/numeros", "atend-c2-1", "A"))).isEqualTo(201);
		assertThat(status(comoCliente(USUARIO_DE_B, "/api/numeros", "atend-c2-2", "B"))).isEqualTo(403);
	}
}
