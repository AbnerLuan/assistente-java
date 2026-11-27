package br.com.confirmia.assistente.atendimento.relatorios;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * Base dos testes dos relatórios (spec R): ATENDIMENTO, o cliente 1 (a instalação, "A") e o cliente 2 ("B"), as quatro chaves ligadas e o laço de 1 h desligado (os testes
 * chamam a volta direto, com o relógio fixo). Sem rede, nenhum dado real: nomes, telefones e textos sintéticos.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.relatorios.ativo=true", "assistente.relatorios.marcos.ativo=true", "assistente.relatorios.mensal.ativo=true",
		"assistente.relatorios.tarefas-de-fundo=false"})
abstract class BaseDosRelatorios extends TesteDaEquipe {

	protected static final long USUARIO_GESTAO_B = 290;
	protected static final long USUARIO_RECEPCAO_B = 291;
	protected static final long USUARIO_GESTAO_A = 190;
	/** Seg a sex, das 8 às 12. */
	protected static final String HORARIO = "{\"seg\":[[\"08:00\",\"12:00\"]],\"ter\":[[\"08:00\",\"12:00\"]],\"qua\":[[\"08:00\",\"12:00\"]],\"qui\":[[\"08:00\",\"12:00\"]],\"sex\":[[\"08:00\",\"12:00\"]]}";

	@BeforeEach
	void semearOsClientes() {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0));
		criarCliente(2, "Clinica Sintetica B", "ativo");
	}

	/** O perfil "Gestão": os números e os relatórios (emitir também). */
	protected static Map<String, String> gestao() {
		return Map.of("atendimento_indicadores", "ver", "cliente_relatorio", "editar");
	}

	/** O perfil "Recepção": conversas e fila, sem relatórios. */
	protected static Map<String, String> recepcao() {
		return Map.of("atendimento_conversas", "editar", "atendimento_fila", "ver");
	}

	/** Um usuário do cliente com as funções dadas; devolve o token da sessão dele. */
	protected String usuarioDoCliente(long cliente, long id, String login, Map<String, String> funcoes) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login + "', 'x', false, now(), now())");
		funcoes.forEach((funcao, nivel) -> comandos
				.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + funcao + "', '" + nivel + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(cliente, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	/** Um número do cliente com horário comercial e IA primeiro. */
	protected static void numeroDoCliente(long cliente, long numeroId, String instancia) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (" + numeroId + ", '" + instancia + "', 'Recepcao " + numeroId
						+ "', '550000000" + numeroId + "', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (" + numeroId + ", 'ia_primeiro', '" + HORARIO
						+ "', 'America/Sao_Paulo', now())");
	}

	/** Uma conversa: a mensagem do contato em {@code quando} e a resposta da IA minutos depois. */
	protected static void conversaComResposta(long cliente, long conversaId, long numeroId, String quando, int minutosAteResponder, String textoDoContato) {
		LocalDateTime t = LocalDateTime.parse(quando);
		String jid = "55429999" + String.format("%05d", conversaId) + "@s.whatsapp.net";
		PostgresDeTeste.compartilhado().semearComoDono(cliente,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + conversaId + ", " + numeroId + ", '" + jid
						+ "', 'Contato Sintetico " + conversaId + "', 'individual', '" + quando + "')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + conversaId + ", 'ia', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + conversaId + ", '" + jid + "', 'user', '" + textoDoContato
						+ "', '" + quando + "')",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + conversaId + ", '" + jid + "', 'assistant', 'ola', '"
						+ t.plusMinutes(minutosAteResponder) + "')");
	}

	/** O cliente em teste: a equipe o aprovou neste instante (o "dia 1" do teste), no fuso da instalação (offset -03:00). */
	protected static void aprovadoEm(long cliente, String instanteComOffset) {
		naCamada("INSERT INTO equipe.ativacao (cliente_id, responsavel_usuario_id, nicho, origem, criado_em, aprovado_em) VALUES (" + cliente
				+ ", 1, 'estetica', 'equipe', now(), '" + instanteComOffset + "')");
	}

	/** Uma assinatura criada em {@code criadoEm}; {@code testeAte} pode ser nulo. A assinatura viva é a que vale para o início do teste. */
	protected static void assinatura(long cliente, String estado, String criadoEm, String testeAte) {
		naCamada("INSERT INTO equipe.plano (id, codigo, nome, preco_mensal_centavos) VALUES (1, 'essencial', 'Essencial', 1000) ON CONFLICT DO NOTHING",
				"INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, teste_ate, criado_em, atualizado_em) VALUES (" + cliente
						+ ", 1, 'mensal', '" + estado + "', " + (testeAte == null ? "NULL" : "'" + testeAte + "'") + ", '" + criadoEm + "', now())");
	}

	/** Quantos relatórios do tipo o cliente tem (superusuário: passa pelo RLS). */
	protected static long quantos(long cliente, String tipo) {
		return Long.parseLong(comoSuperusuario("SELECT count(*) FROM relatorio_emitido WHERE tenant_id = " + cliente + " AND tipo = '" + tipo + "'"));
	}

	protected static String campo(long cliente, String tipo, String coluna) {
		return comoSuperusuario(
				"SELECT " + coluna + "::text FROM relatorio_emitido WHERE tenant_id = " + cliente + " AND tipo = '" + tipo + "' ORDER BY id LIMIT 1");
	}
}
