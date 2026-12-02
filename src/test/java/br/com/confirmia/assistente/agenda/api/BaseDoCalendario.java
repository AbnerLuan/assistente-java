package br.com.confirmia.assistente.agenda.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.agenda.ConsultaDeHorarios;
import br.com.confirmia.assistente.agenda.MotorDeHorarios;
import br.com.confirmia.assistente.agenda.Opcao;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;
import br.com.confirmia.assistente.ia.ClienteAnthropic;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes do calendário da agenda (spec AG3) por HTTP, no cliente 2 com a chave geral ligada e a função {@code agenda} ligada pela equipe. Fuso {@code America/Sao_Paulo}, expediente de
 * segunda a sexta das 09:00 às 18:00, passo de 30 min, uma profissional (Carla) e o serviço "Limpeza de pele" (60 min). Hoje é quinta, 15/10/2026, 14:30 (relógio injetado). Evolution só a falsa
 * no loopback; modelo mockado; dados sintéticos.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste", "assistente.painel-cliente.ativo=true",
		"assistente.agenda.ativo=true",
		"assistente.atendimento.provedor=nuvem", "assistente.anthropic-api-key=chave-falsa-curta", "assistente.email.segundo-plano=false"})
abstract class BaseDoCalendario extends TesteDaEquipe {

	static final String B = "/api/cliente/agenda";
	static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
	static final String HORARIO = "{\"seg\":[[\"09:00\",\"18:00\"]],\"ter\":[[\"09:00\",\"18:00\"]],\"qua\":[[\"09:00\",\"18:00\"]],\"qui\":[[\"09:00\",\"18:00\"]],\"sex\":[[\"09:00\",\"18:00\"]]}";
	static final String INSTANCIA = "atend-c2-201";
	static final long NUMERO = 201;
	static final String JID_ANA = "5542999990001@s.whatsapp.net";
	static final String JID_ANA2 = "5542999990002@s.whatsapp.net";

	@DynamicPropertySource
	static void evolutionViva(DynamicPropertyRegistry registro) {
		registro.add("assistente.evolution-url", () -> EvolutionFalsa.compartilhada().url());
	}

	@MockitoBean(name = "clienteDaNuvem")
	ClienteAnthropic nuvem;
	@Autowired
	OperacoesDaAgenda operacoes;
	@Autowired
	MotorDeHorarios motor;

	final EvolutionFalsa evo = EvolutionFalsa.compartilhada();
	String responsavel;
	String recepcao;
	String soVer;
	String semFuncao;
	String semEnvio;
	long agendaId;
	long carla;
	long limpeza;

	@BeforeEach
	void semearCalendario() throws Exception {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 14, 30, 0));
		evo.zerar();
		criarCliente(2, "Clinica Sintetica B", "ativo");
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (" + NUMERO + ", '" + INSTANCIA
						+ "', 'Recepcao', '5500000000201', 'conectado', now())",
				"INSERT INTO atendimento_config (numero_id, modo, horario_json, fuso, atualizado_em) VALUES (" + NUMERO + ", 'ia_primeiro', '" + HORARIO
						+ "', 'America/Sao_Paulo', now())");
		evo.instancia(INSTANCIA, "open", "5500000000201@s.whatsapp.net");
		responsavel = usuario(290, "resp.b",
				Map.of("cliente_config", "editar", "agenda", "editar", "atendimento_conversas", "editar", "atendimento_envio", "editar"));
		recepcao = usuario(291, "rec.b", Map.of("agenda", "editar", "atendimento_conversas", "editar", "atendimento_envio", "editar"));
		soVer = usuario(292, "ver.b", Map.of("agenda", "ver", "atendimento_conversas", "ver"));
		semFuncao = usuario(293, "sem.b", Map.of("atendimento_conversas", "editar", "cliente_config", "editar"));
		semEnvio = usuario(294, "semenvio.b", Map.of("agenda", "editar", "atendimento_conversas", "editar"));
		var r = pedirFora("PUT", "/api/equipe/clientes/2/acessos/agenda", tokenDoDonoDaEquipe(), "{\"ligada\":true,\"motivo\":\"teste da agenda\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		if (!agendaConfigurada()) {
			return;
		}
		// abrir a agenda cria a padrão (e aponta o número); a configuração é a da clínica de teste
		assertThat(status(get(recepcao, ""))).isEqualTo(200);
		assertThat(status(pedirFora("PUT", B + "/configuracao", responsavel, "{\"expediente\":" + HORARIO + ",\"fuso\":\"America/Sao_Paulo\"}")))
				.isEqualTo(200);
		agendaId = Long.parseLong(comoSuperusuario("SELECT id FROM agenda WHERE tenant_id = 2"));
		carla = Long.parseLong(comoSuperusuario("SELECT id FROM agenda_recurso WHERE tenant_id = 2 ORDER BY id LIMIT 1"));
		var s = pedirFora("POST", B + "/servicos", responsavel, "{\"nome\":\"Limpeza de pele\",\"duracao_min\":60}");
		assertThat(status(s)).as(texto(s)).isEqualTo(201);
		limpeza = corpo(s).get("id").asLong();
		assertThat(status(pedirFora("POST", B + "/ligar", responsavel, null))).isEqualTo(200);
	}

	/** Com a chave geral desligada (subclasse), não há agenda para configurar: só os usuários e a função ligada. */
	boolean agendaConfigurada() {
		return true;
	}

	/** Muda o relógio e emite de novo o token de cada usuário (o token vence uma hora depois de emitido, pelo relógio injetado). */
	void irPara(LocalDateTime quando) {
		relogio.definir(quando);
		responsavel = tokenDoUsuario(290);
		recepcao = tokenDoUsuario(291);
		soVer = tokenDoUsuario(292);
		semFuncao = tokenDoUsuario(293);
		semEnvio = tokenDoUsuario(294);
	}

	String usuario(long id, String login, Map<String, String> funcoes) {
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + id + ", '" + login + "', '"
				+ login
				+ "', 'x', false, now(), now())");
		funcoes.forEach((f, n) -> comandos.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", '" + f + "', '" + n + "')"));
		PostgresDeTeste.compartilhado().semearComoDono(2, comandos.toArray(String[]::new));
		return tokenDoUsuario(id);
	}

	MvcResult get(String token, String rota) {
		return pedirFora("GET", B + rota, token, null);
	}

	MvcResult post(String token, String rota, String corpo) {
		return pedirFora("POST", B + rota, token, corpo);
	}

	/** Uma conversa individual do número (apontado para a agenda), autorizada, no atendimento. Devolve o id. */
	long conversa(String jid, String apelido) {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, destino_modulo, autorizada, criada_em) VALUES (" + NUMERO
						+ ", '" + jid + "', "
						+ (apelido == null ? "NULL" : "'" + apelido + "'") + ", 'individual', 'MODULO', NULL, 'atendimento', true, now())");
		long id = Long.parseLong(comoSuperusuario("SELECT id FROM conversa WHERE tenant_id = 2 AND jid = '" + jid + "'"));
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + id + ", 'ia', now())");
		return id;
	}

	/** O corpo de marcar para o serviço de limpeza com a Carla, contato novo. */
	static String corpoDeMarcar(long servico, String inicio, String nome) {
		return "{\"servico_id\":" + servico + ",\"inicio\":\"" + inicio + "\",\"recursos\":{},\"contato\":{\"nome\":\"" + nome
				+ "\"},\"observacao\":\"\",\"encaixe\":false}";
	}

	/** Marca pelo painel (como a recepção) e devolve o compromisso. */
	JsonNode marcar(String inicio, String nome) {
		var r = post(recepcao, "/compromissos", corpoDeMarcar(limpeza, inicio, nome));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return corpo(r);
	}

	/** O que o motor (o que a IA usará) oferece no dia, com todos os horários livres do dia. */
	java.util.List<String> livres(String dia) {
		var d = java.time.LocalDate.parse(dia);
		return ForaDoContexto.chamar(() -> ContextoDoCliente.executar(new IdDoCliente(2),
				() -> motor.horariosLivres(
						new ConsultaDeHorarios(agendaId, limpeza, d.atStartOfDay(SP).toInstant(), d.plusDays(1).atStartOfDay(SP).toInstant(), null, null, 50))))
				.stream()
				.map(Opcao::inicio).map(i -> i.atZone(SP).toLocalTime().toString()).toList();
	}
}
