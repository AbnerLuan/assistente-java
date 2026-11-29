package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.equipe.suporte.LeituraEmCadaCliente;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * Spec O, O4 (CAO4.1, CAO.T): a fila única "Esperando a equipe (todos os clientes)" soma as conversas de B e de C com o nome de cada cliente em cada linha, na camada da equipe, e nada além
 * do permitido: nem o texto de uma mensagem, nem o telefone, nem o {@code jid}, nem o motivo livre. Ficam de fora o contato que a IA não responde (G3), o bloqueado e a conversa que não
 * está esperando. O usuário do cliente (mesmo com todas as funções) e a sessão de acesso da equipe recebem 403.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true"})
class EsperandoEntreClientesTest extends TesteDaEquipe {

	private static final long USUARIO_DE_B = 290;
	private static final long B = 2;
	private static final long C = 3;

	private String tokenDeB;

	@BeforeEach
	void semear() {
		criarCliente(B, "Cliente B", "ativo");
		criarCliente(C, "Cliente C", "ativo");
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + USUARIO_DE_B
				+ ", 'bia.b', 'bia.b', 'x', false, now(), now())");
		for (String funcao : CatalogoDePermissoes.funcoesDoPerfil("ATENDIMENTO")) {
			comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + USUARIO_DE_B + ", '" + funcao + "', '"
					+ CatalogoDePermissoes.nivelMaximo(funcao) + "')");
		}
		PostgresDeTeste.compartilhado().semearComoDono(B, comandos.toArray(String[]::new));
		tokenDeB = tokenDoUsuario(USUARIO_DE_B);
		numero(B, 201);
		numero(C, 301);
		// B: duas esperando (a mais antiga é a de B), uma ignorada, uma bloqueada, uma com a IA
		conversa(B, 2011, 201, "Bia da B", "5500000000011", "estado = 'humano', aguardando_humano_desde = '2026-10-15T08:00:00'");
		conversa(B, 2012, 201, "Beto da B", "5500000000012", "estado = 'humano', aguardando_humano_desde = '2026-10-15T09:00:00'");
		conversa(B, 2013, 201, "Ignorada da B", "5500000000013", "estado = 'humano', aguardando_humano_desde = '2026-10-15T07:00:00'");
		conversa(B, 2014, 201, "Bloqueado da B", "5500000000014", "estado = 'humano', aguardando_humano_desde = '2026-10-15T07:30:00'");
		conversa(B, 2015, 201, "Com a IA da B", "5500000000015", "estado = 'ia'");
		PostgresDeTeste.compartilhado().semearComoDono(B,
				"INSERT INTO contato_ignorado (numero_id, contato, apelido, criado_em, criado_por) VALUES (201, '5500000000013', 'Ignorada da B', now(), 'teste')",
				"INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (201, '5500000000014@s.whatsapp.net', 'pediu', now())");
		// C: uma esperando, mais antiga que as de B
		conversa(C, 3011, 301, "Caio da C", "5500000000021", "estado = 'humano', aguardando_humano_desde = '2026-10-14T18:00:00'");
	}

	private static void numero(long cliente, long numero) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (" + numero + ", 'atend-" + numero + "', 'Recepcao " + numero
						+ "', '5500000" + numero + "', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, fuso, atualizado_em) VALUES (" + numero + ", 'ia_primeiro', 'America/Sao_Paulo', now())");
	}

	private static void conversa(long cliente, long id, long numero, String nome, String telefone, String estado) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + id + ", " + numero + ", '" + telefone
						+ "@s.whatsapp.net', '" + nome
						+ "', 'individual', '2026-10-14T10:00:00')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em, motivo_transferencia) VALUES (" + id
						+ ", 'ia', now(), 'MOTIVO-LIVRE-SECRETO')",
				"UPDATE atendimento_conversa SET " + estado + " WHERE conversa_id = " + id,
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + id + ", '" + telefone
						+ "@s.whatsapp.net', 'user', 'TEXTO-SECRETO-" + id
						+ "', '2026-10-15T07:00:00')");
	}

	@Test
	void cao4_1_a_fila_soma_os_clientes_com_o_nome_de_cada_um_e_a_espera_maior_primeiro() {
		var r = obterFora("/api/equipe/esperando", tokenDoDonoDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var corpo = corpo(r);
		assertThat(corpo.get("total").asLong()).isEqualTo(3);
		assertThat(corpo.get("clientes_com_falha").asLong()).isZero();
		var conversas = corpo.get("conversas");
		assertThat(conversas.size()).isEqualTo(3);
		// a de C (14/10 18h) vem antes das de B (15/10 08h e 09h)
		assertThat(conversas.get(0).get("cliente_nome").asString()).isEqualTo("Cliente C");
		assertThat(conversas.get(0).get("cliente_id").asLong()).isEqualTo(C);
		assertThat(conversas.get(0).get("nome").asString()).isEqualTo("Caio da C");
		assertThat(conversas.get(0).get("conversa_id").asLong()).isEqualTo(3011);
		assertThat(conversas.get(1).get("cliente_nome").asString()).isEqualTo("Cliente B");
		assertThat(conversas.get(1).get("nome").asString()).isEqualTo("Bia da B");
		assertThat(conversas.get(2).get("nome").asString()).isEqualTo("Beto da B");
		var clientes = corpo.get("clientes");
		assertThat(clientes.size()).isEqualTo(2);
		assertThat(clientes.get(0).get("nome").asString()).isEqualTo("Cliente B");
		assertThat(clientes.get(0).get("total").asLong()).isEqualTo(2);
		assertThat(clientes.get(1).get("total").asLong()).isEqualTo(1);
	}

	@Test
	void cao4_1_fica_de_fora_o_contato_ignorado_o_bloqueado_e_quem_nao_espera() {
		String texto = texto(obterFora("/api/equipe/esperando", tokenDoDonoDaEquipe()));
		assertThat(texto).doesNotContain("Ignorada da B").doesNotContain("Bloqueado da B").doesNotContain("Com a IA da B");
	}

	@Test
	void cao_t_so_contagens_e_nomes_de_contato_nenhum_texto_telefone_jid_ou_motivo_livre() {
		String texto = texto(obterFora("/api/equipe/esperando", tokenDoDonoDaEquipe()));
		assertThat(texto).doesNotContain("TEXTO-SECRETO").doesNotContain("MOTIVO-LIVRE-SECRETO").doesNotContain("5500000000").doesNotContain("whatsapp.net")
				.doesNotContain("jid").doesNotContain("telefone").doesNotContain("ultima_mensagem").doesNotContain("motivo");
		for (var linha : corpo(obterFora("/api/equipe/esperando", tokenDoDonoDaEquipe())).get("conversas")) {
			assertThat(linha.propertyNames()).containsExactlyInAnyOrder("cliente_id", "cliente_nome", "conversa_id", "numero_id", "numero_apelido", "nome",
					"desde");
		}
	}

	@Test
	void cao_t_o_usuario_do_cliente_e_a_sessao_de_acesso_recebem_403() {
		var doUsuario = obterFora("/api/equipe/esperando", tokenDeB);
		assertThat(status(doUsuario)).isEqualTo(403);
		assertThat(texto(doUsuario)).isEqualTo("{\"detail\":\"master\"}");
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), B, "ver", null));
		assertThat(status(obterFora("/api/equipe/esperando", acesso))).isEqualTo(403);
		assertThat(status(obterFora("/api/equipe/esperando", null))).isEqualTo(401);
	}

	@Test
	void cao4_1_cliente_sem_fila_nao_aparece_e_a_leitura_de_um_nao_toca_nos_outros() {
		comoSuperusuarioExecutar("UPDATE atendimento_conversa SET estado = 'ia', aguardando_humano_desde = NULL WHERE conversa_id IN (3011)");
		var corpo = corpo(obterFora("/api/equipe/esperando", tokenDoDonoDaEquipe()));
		assertThat(corpo.get("total").asLong()).isEqualTo(2);
		assertThat(corpo.get("clientes").size()).isEqualTo(1);
		assertThat(corpo.get("clientes").get(0).get("cliente_id").asLong()).isEqualTo(B);
	}

	@Autowired
	private LeituraEmCadaCliente leituraEmCadaCliente;

	@Test
	void cao_t_a_leitura_roda_no_contexto_de_cada_cliente_e_a_falha_de_um_nao_derruba_os_outros() {
		var visto = new java.util.ArrayList<Long>();
		var leitura = leituraEmCadaCliente.ler(List.of("ativo"), () -> {
			long cliente = ContextoDoCliente.exigir().valor();
			visto.add(cliente);
			if (cliente == B) {
				throw new IllegalStateException("falha sintética do cliente B");
			}
			// o RLS vale: só as conversas do cliente da vez
			return Long.parseLong(comoClienteAtual());
		});
		// a instalação (cliente 1) também é ativa e entra na volta, sem conversas
		assertThat(visto).containsExactly(1L, B, C);
		assertThat(leitura.falhas()).isEqualTo(1);
		assertThat(leitura.clientes()).extracting(c -> c.clienteId()).containsExactly(1L, C);
		var deC = leitura.clientes().get(1);
		assertThat(deC.nome()).isEqualTo("Cliente C");
		assertThat(deC.valor()).isEqualTo(1L);
		assertThat(leitura.clientes().get(0).valor()).isZero();
	}

	@Autowired
	private org.springframework.jdbc.core.simple.JdbcClient jdbc;

	private String comoClienteAtual() {
		return String.valueOf(jdbc.sql("SELECT count(*) FROM conversa").query(Long.class).single());
	}
}
