package br.com.confirmia.assistente.suporte;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * Base dos testes do suporte (spec Suporte, S1 e S2): ATENDIMENTO com a chave ligada, o cliente 1 (a instalação, "A") e o cliente 2 ("B"). Relógio fixo (quinta
 * 15/10/2026 14:30), a fotografia chamada direto (o laço de fundo fica desligado nos testes), sem rede. Nomes, telefones e textos sintéticos, nenhum dado real.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.suporte.ativo=true"})
abstract class BaseDoSuporte extends TesteDaEquipe {

	protected static final long A = 1;
	protected static final long B = 2;
	protected static final LocalDateTime AGORA = LocalDateTime.of(2026, 10, 15, 14, 30, 0);
	protected static final String LISTA = "/api/equipe/suporte/clientes";

	@BeforeEach
	void cenarioBase() {
		relogio.definir(AGORA);
		criarCliente(B, "Clinica Sintetica B", "ativo");
	}

	protected static void semear(long cliente, String... comandos) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos);
	}

	/** Um número do cliente com o status dado desde {@code statusEm}. */
	protected static void numero(long cliente, long id, String status, String statusEm) {
		semear(cliente,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, status_em, criado_em) VALUES (" + id + ", 'inst-" + id + "', 'Recepcao " + id
						+ "', '550000000" + id + "', '" + status + "', '" + statusEm + "', now())");
	}

	protected static void conversaComMensagens(long cliente, long conversaId, long numeroId, String jid, String... instantesDoContato) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + conversaId + ", " + numeroId + ", '" + jid
				+ "', 'Contato Sintetico', 'individual', now())");
		for (String instante : instantesDoContato) {
			comandos.add("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + conversaId + ", '" + jid + "', 'user', 'oi', '"
					+ instante + "')");
		}
		semear(cliente, comandos.toArray(String[]::new));
	}

	protected static void limiteDeCusto(long cliente, String usd) {
		semear(cliente, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (" + cliente + ", " + usd
				+ ") ON CONFLICT (tenant_id) DO UPDATE SET custo_ia_mes_usd = " + usd);
	}

	protected static void custoDeIa(long cliente, String usd, String quando) {
		semear(cliente, "INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'atendimento_resposta', " + usd + ", '" + quando + "')");
	}

	protected static String resumo(long cliente, String coluna) {
		return naCamadaTexto("SELECT " + coluna + " FROM equipe.resumo_do_cliente WHERE cliente_id = " + cliente);
	}

	protected static final long USUARIO_DE_A = 190;
	protected static final long USUARIO_DE_B = 290;

	/** Um usuário do painel do cliente com as funções dadas (SQL do dono, no cliente dele); devolve o token da sessão dele. */
	protected String usuarioDoCliente(long cliente, long id, String login, Map<String, String> funcoes) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login
				+ "', 'x', false, now(), now())");
		funcoes.forEach((funcao, nivel) -> comandos
				.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + funcao + "', '" + nivel + "')"));
		semear(cliente, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	protected String tokenDoUsuarioDeA() {
		return usuarioDoCliente(A, USUARIO_DE_A, "ana.a", Map.of("atendimento_indicadores", "ver"));
	}
}
