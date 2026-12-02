package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;
import br.com.confirmia.assistente.ia.ClienteAnthropic;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * Base dos testes da AG8 por HTTP, no cliente 2 com a chave geral ligada e a função {@code agenda} ligada pela equipe (a rota de sempre). Fuso {@code America/Sao_Paulo}, seg a sex 09:00-18:00
 * (agenda e número), uma profissional (Carla) e o serviço "Limpeza de pele". Hoje é segunda 14/12/2026 10:00 (relógio injetado). Evolution só a falsa no loopback; modelo mockado; nenhum
 * WhatsApp real; dados sintéticos.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.agenda.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta", "assistente.email.segundo-plano=false",
		"assistente.relatorios.ativo=true"})
abstract class BaseDaAgendaNoPainel extends TesteDaEquipe {

	static final long CLIENTE = 2;
	static final String HORARIO = "{\"seg\":[[\"09:00\",\"18:00\"]],\"ter\":[[\"09:00\",\"18:00\"]],\"qua\":[[\"09:00\",\"18:00\"]],\"qui\":[[\"09:00\",\"18:00\"]],\"sex\":[[\"09:00\",\"18:00\"]]}";
	static final String INSTANCIA = "atend-c2-201";
	static final long NUMERO = 201;

	@DynamicPropertySource
	static void evolutionViva(DynamicPropertyRegistry registro) {
		registro.add("assistente.evolution-url", () -> EvolutionFalsa.compartilhada().url());
	}

	@MockitoBean(name = "clienteDaNuvem")
	ClienteAnthropic nuvem;

	final EvolutionFalsa evo = EvolutionFalsa.compartilhada();
	String responsavel;
	String soIndicadores;
	String semIndicadores;
	long agendaId;
	long carla;
	long limpeza;
	long conversa;

	@BeforeEach
	void semearAgendaNoPainel() {
		relogio.definir(LocalDateTime.of(2026, 12, 14, 10, 0, 0));
		evo.zerar();
		criarCliente(CLIENTE, "Clinica Sintetica B", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (" + NUMERO + ", '" + INSTANCIA
						+ "', 'Recepcao', '5500000000201', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (" + NUMERO + ", 'ia_primeiro', '" + HORARIO
						+ "', 'America/Sao_Paulo', now())");
		evo.instancia(INSTANCIA, "open", "5500000000201@s.whatsapp.net");
		responsavel = usuario(290, "resp.b", Map.of("cliente_config", "editar", "agenda", "editar", "atendimento_conversas", "editar",
				"atendimento_indicadores", "ver", "cliente_relatorio", "ver"));
		soIndicadores = usuario(291, "ind.b", Map.of("atendimento_indicadores", "ver"));
		semIndicadores = usuario(292, "sem.b", Map.of("agenda", "ver"));
		mudarFuncao(true);
		// abrir a agenda cria a padrão (e aponta o número); a configuração é a da clínica de teste
		assertThat(status(pedirFora("GET", "/api/cliente/agenda", responsavel, null))).isEqualTo(200);
		assertThat(status(pedirFora("PUT", "/api/cliente/agenda/configuracao", responsavel, "{\"expediente\":" + HORARIO + ",\"fuso\":\"America/Sao_Paulo\"}")))
				.isEqualTo(200);
		agendaId = Long.parseLong(comoSuperusuario("SELECT id FROM agenda WHERE tenant_id = " + CLIENTE));
		carla = Long.parseLong(comoSuperusuario("SELECT id FROM agenda_recurso WHERE tenant_id = " + CLIENTE + " ORDER BY id LIMIT 1"));
		var s = pedirFora("POST", "/api/cliente/agenda/servicos", responsavel, "{\"nome\":\"Limpeza de pele\",\"duracao_min\":60}");
		assertThat(status(s)).as(texto(s)).isEqualTo(201);
		limpeza = corpo(s).get("id").asLong();
		assertThat(status(pedirFora("POST", "/api/cliente/agenda/ligar", responsavel, null))).isEqualTo(200);
		conversa = conversa("5542999990001@s.whatsapp.net");
	}

	/** Liga ou desliga a função {@code agenda} do cliente pela rota da equipe (a que grava o histórico). */
	void mudarFuncao(boolean ligada) {
		var r = pedirFora("PUT", "/api/equipe/clientes/" + CLIENTE + "/acessos/agenda", tokenDoDonoDaEquipe(),
				"{\"ligada\":" + ligada + ",\"motivo\":\"teste da AG8\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
	}

	String usuario(long id, String login, Map<String, String> funcoes) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login
				+ "', 'x', false, now(), now())");
		funcoes.forEach((f, n) -> comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + f + "', '" + n + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	/** Uma conversa individual do número, autorizada. Devolve o id. */
	long conversa(String jid) {
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) VALUES (" + NUMERO
						+ ", '" + jid
						+ "', NULL, 'individual', 'MODULO', NULL, 'atendimento', true, now())");
		long id = Long.parseLong(comoSuperusuario("SELECT id FROM conversa WHERE tenant_id = " + CLIENTE + " AND jid = '" + jid + "'"));
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE,
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + id + ", 'ia', now())");
		return id;
	}

	/** "2026-12-14T10:00" em São Paulo como literal do PostgreSQL. */
	static String l(String local) {
		var t = LocalDateTime.parse(local);
		return "'" + t.toLocalDate() + " " + t.toLocalTime() + "-03'::timestamptz";
	}

	/** Um compromisso do serviço de limpeza, da conversa dada (ou sem), e os eventos dele (tipo, origem, momento local e, no criado de quem nasceu pendente, o quarto campo "pendente"). */
	void compromisso(long id, String origem, Long conversaId, String situacao, String inicio, String fim, String... eventos) {
		var comandos = new ArrayList<String>();
		comandos.add(
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES ("
						+ id
						+ ", " + agendaId + ", " + limpeza + ", " + conversaId + ", 'Contato " + id + "', " + l(inicio) + ", " + l(fim) + ", '" + situacao
						+ "', '" + origem + "', now(), now())");
		for (String e : eventos) {
			String[] p = e.split("\\|");
			// o quarto campo "pendente" é a marca do criado de quem nasceu pendente (de_inicio = início), como a operação real grava
			String deInicio = p.length > 3 && p[3].equals("pendente") ? l(inicio) : "NULL";
			comandos.add("INSERT INTO agenda_evento (compromisso_id, tipo, origem, de_inicio, em) VALUES (" + id + ", '" + p[0] + "', '" + p[1] + "', "
					+ deInicio + ", " + l(p[2]) + ")");
		}
		PostgresDeTeste.compartilhado().semearComoDono(CLIENTE, comandos.toArray(String[]::new));
	}

	MvcResult get(String token, String url) {
		return pedirFora("GET", url, token, null);
	}
}
