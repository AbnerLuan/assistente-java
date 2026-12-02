package br.com.confirmia.assistente.cliente;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.teste.BaseDoCadastro;
import br.com.confirmia.assistente.base.teste.CarteiroFalso;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * Base dos testes do painel do cliente (spec P): ATENDIMENTO, o cliente 1 (a instalação, "A") e o cliente 2 ("B", um cliente que não é o da instalação), cada um com um usuário.
 * Relógio fixo (quinta 15/10/2026 14:30), sem rede, nenhum dado real: telefones e nomes sintéticos. O número do suporte é fictício. O carteiro de e-mail é o falso (spec E: o convite da
 * Equipe sai por e-mail), na memória do processo.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste",
		"assistente.painel-cliente.suporte-whatsapp=5500000000000", "assistente.email.segundo-plano=false"})
@Import(BaseDoCadastro.ConfigDoCarteiro.class)
abstract class BaseDoPainelDoCliente extends TesteDaEquipe {

	@Autowired
	protected CarteiroFalso carteiro;

	protected static final long USUARIO_DE_B = 290;
	protected static final long USUARIO_DE_A = 190;
	protected static final String WHATSAPP_FICTICIO_DO_SUPORTE = "5500000000000";
	/** Seg a sex, das 8 às 12. */
	protected static final String HORARIO = "{\"seg\":[[\"08:00\",\"12:00\"]],\"ter\":[[\"08:00\",\"12:00\"]],\"qua\":[[\"08:00\",\"12:00\"]],\"qui\":[[\"08:00\",\"12:00\"]],\"sex\":[[\"08:00\",\"12:00\"]]}";

	@BeforeEach
	void semearOsClientes() {
		carteiro.zerar();
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0));
		criarCliente(2, "Clinica Sintetica B", "ativo");
	}

	/** Um usuário do cliente com as funções dadas (SQL do dono, no cliente dele); devolve o token da sessão dele. */
	protected String usuarioDoCliente(long cliente, long id, String login, Map<String, String> funcoes) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login
				+ "', 'x', false, now(), now())");
		funcoes.forEach((funcao, nivel) -> comandos
				.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + funcao + "', '" + nivel + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	/** O responsável sintético: as funções do cliente no nível mais alto (as técnicas ficam de fora, de propósito). */
	protected static Map<String, String> funcoesDoCliente() {
		return Map.of("numeros", "editar", "atendimento_indicadores", "ver", "atendimento_conversas", "editar", "atendimento_envio", "editar",
				"atendimento_fila", "ver",
				"atendimento_bloqueios", "editar", "atendimento_exclusao", "editar", "agenda", "editar");
	}

	/** Todas as funções do perfil no nível mais alto, inclusive as técnicas (gravadas por SQL, como se a equipe as tivesse dado). */
	protected static Map<String, String> todasAsFuncoes() {
		var todas = new java.util.LinkedHashMap<String, String>();
		for (String funcao : CatalogoDePermissoes.funcoesDoPerfil("ATENDIMENTO")) {
			todas.put(funcao, CatalogoDePermissoes.nivelMaximo(funcao));
		}
		return todas;
	}

	protected MvcResult painelComo(String token) {
		return obterFora("/api/cliente/painel", token);
	}

	/** Um número do cliente com a configuração mínima (horário comercial, IA primeiro). */
	protected static void numeroDoCliente(long cliente, long numeroId, String instancia, String status) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (" + numeroId + ", '" + instancia + "', 'Recepcao " + numeroId
						+ "', '550000000" + numeroId + "', '" + status + "', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (" + numeroId + ", 'ia_primeiro', '" + HORARIO
						+ "', 'America/Sao_Paulo', now())");
	}

	/** Uma conversa com a mensagem do contato e a resposta da IA minutos depois. */
	protected static void conversaComResposta(long cliente, long conversaId, long numeroId, String jid, String quando, int minutosAteResponder) {
		LocalDateTime t = LocalDateTime.parse(quando);
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + conversaId + ", " + numeroId + ", '" + jid + "', 'Contato "
						+ conversaId
						+ "', 'individual', '" + quando + "')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + conversaId + ", 'ia', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + conversaId + ", '" + jid + "', 'user', 'oi', '" + quando
						+ "')",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + conversaId + ", '" + jid + "', 'assistant', 'ola', '"
						+ t.plusMinutes(minutosAteResponder) + "')");
	}
}
