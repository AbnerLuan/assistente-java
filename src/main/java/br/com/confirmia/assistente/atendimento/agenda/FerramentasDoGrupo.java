package br.com.confirmia.assistente.atendimento.agenda;

import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AgendaDoNumero;
import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.ConsultaDeHorarios;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.ErrosDeValidacao;
import br.com.confirmia.assistente.agenda.MotorDeHorarios;
import br.com.confirmia.assistente.agenda.Opcao;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeBloqueio;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.agenda.Periodo;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.ListaDeEspera;
import br.com.confirmia.assistente.agenda.PedidoDeEspera;
import br.com.confirmia.assistente.agenda.Periodo;
import br.com.confirmia.assistente.agenda.ServicoParaIa;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.atendimento.agenda.LeituraDaEntrada.ArgumentoInvalido;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import tools.jackson.databind.JsonNode;

/**
 * As ferramentas que a equipe tem pelo grupo (AG7, DG7.4): consultar o dia e os contatos, os horários, marcar, remarcar, cancelar, aprovar, bloquear e registrar atendido ou falta. Cada uma reconfere o portão
 * da agenda do número (sem o {@code modo_ia}), age como {@link Autor#grupo()} (nunca encaixe: o conflito volta com o compromisso que ocupa o horário) e devolve ao modelo um código de erro, nunca o texto do
 * erro interno. Qualquer id de outra agenda ou de outro cliente vira {@code nao_encontrado}. O que uma escrita fez volta numa {@code linha} de texto montada aqui, que o laço usa na resposta ao grupo.
 * A {@code agenda_lista_de_espera} (DG7.4) põe uma conversa do número na lista de espera da AG6 (ou a tira, com {@code sair}); com a lista desligada na agenda volta {@code ferramenta_indisponivel}.
 */
@Component
@NoPerfilAtendimento
class FerramentasDoGrupo {

	private static final Logger log = LoggerFactory.getLogger(FerramentasDoGrupo.class);

	static final String DO_DIA = "agenda_do_dia";
	static final String LISTA_DE_ESPERA = "agenda_lista_de_espera";
	static final String CONTATOS = "agenda_contatos";
	static final String HORARIOS = "agenda_horarios";
	static final String MARCAR = "agenda_marcar";
	static final String REMARCAR = "agenda_remarcar";
	static final String CANCELAR = "agenda_cancelar";
	static final String APROVAR = "agenda_aprovar";
	static final String BLOQUEAR = "agenda_bloquear";
	static final String SITUACAO = "agenda_situacao";
	static final String RECADO = "agenda_recado";
	static final String RESPONDER = "responder";
	/** A ordem é fixa (o prefixo do cache do modelo). {@code responder} fecha a lista. */
	static final List<String> NOMES = List.of(DO_DIA, CONTATOS, HORARIOS, MARCAR, REMARCAR, CANCELAR, APROVAR, BLOQUEAR, SITUACAO, LISTA_DE_ESPERA, RECADO,
			RESPONDER);

	/** As que escrevem na agenda: uma por pedido (o lote pede a confirmação da equipe). */
	static final Set<String> ESCRITAS = Set.of(MARCAR, REMARCAR, CANCELAR, APROVAR, BLOQUEAR, SITUACAO, LISTA_DE_ESPERA);
	private static final Duration BUSCA = Duration.ofDays(90);
	private static final int MAXIMO_DO_DIA = 60;
	private static final int MAXIMO_DE_CONTATOS = 5;
	private static final Set<String> CODIGOS_DE_DOMINIO = Set.of("horario_ocupado", "no_passado", "recurso_invalido", "nao_encontrado", "transicao_invalida",
			"conversa_invalida", "limite_de_futuros", "ja_na_lista", "lista_de_espera_desligada");
	private static final Pattern ACENTOS = Pattern.compile("\\p{M}+");

	/** O que a ferramenta devolve: o JSON para o modelo, se é erro de uso, a linha do que foi feito (para a resposta ao grupo), a proposta de recado montada e o aviso que cabe oferecer. */
	record Resultado(Map<String, Object> conteudo, boolean erroDeUso, @Nullable String linha, Linha tipoDaLinha, RecadosDaAgenda.@Nullable Proposta proposta,
			RecadosDaAgenda.@Nullable Aviso aviso) {

		Resultado(Map<String, Object> conteudo, boolean erroDeUso, @Nullable String linha, Linha tipoDaLinha) {
			this(conteudo, erroDeUso, linha, tipoDaLinha, null, null);
		}

		enum Linha {
			NENHUMA, ESCRITA, LISTAGEM, RECUSA
		}

		static Resultado ok(Map<String, Object> conteudo) {
			return new Resultado(conteudo, false, null, Linha.NENHUMA);
		}

		static Resultado comLinha(Map<String, Object> conteudo, String linha, Linha tipo) {
			return new Resultado(conteudo, false, linha, tipo);
		}

		static Resultado erro(String codigo) {
			return new Resultado(new LinkedHashMap<>(Map.of("erro", codigo)), "ferramenta_indisponivel".equals(codigo) || "argumentos_invalidos".equals(codigo),
					null,
					Linha.NENHUMA);
		}

		boolean deuErro() {
			return conteudo.containsKey("erro");
		}
	}

	/** Em nome de quem: o número que trata o grupo e a agenda dele. */
	record Contexto(long numeroId, AgendaDoNumero agenda) {
	}

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final OperacoesDaAgenda operacoes;
	private final MotorDeHorarios motor;
	private final JdbcClient jdbc;
	private final Clock relogio;
	private final ListaDeEspera espera;
	private final RecadosDaAgenda recados;

	FerramentasDoGrupo(PortaoDaAgenda portao, ConsultasDaAgenda consultas, OperacoesDaAgenda operacoes, MotorDeHorarios motor, JdbcClient jdbc, Clock relogio,
			ListaDeEspera espera, RecadosDaAgenda recados) {
		this.portao = portao;
		this.consultas = consultas;
		this.operacoes = operacoes;
		this.motor = motor;
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.espera = espera;
		this.recados = recados;
	}

	// --- as definições (o que vai em "tools") ---

	private static Map<String, Object> campo(String tipo, String descricao) {
		var c = new LinkedHashMap<String, Object>();
		c.put("type", tipo);
		c.put("description", descricao);
		return c;
	}

	private static Map<String, Object> definicao(String nome, String descricao, Map<String, Object> propriedades, List<String> obrigatorios) {
		var esquema = new LinkedHashMap<String, Object>();
		esquema.put("type", "object");
		esquema.put("properties", propriedades);
		esquema.put("required", obrigatorios);
		esquema.put("additionalProperties", false);
		var f = new LinkedHashMap<String, Object>();
		f.put("name", nome);
		f.put("description", descricao);
		f.put("input_schema", esquema);
		return java.util.Collections.unmodifiableMap(f);
	}

	static List<Map<String, Object>> definicoes() {
		var doDia = new LinkedHashMap<String, Object>();
		doDia.put("data", campo("string", "Dia AAAA-MM-DD."));
		doDia.put("recurso_id", campo("integer", "Opcional: só os compromissos deste profissional, sala ou aparelho."));
		var contatos = new LinkedHashMap<String, Object>();
		contatos.put("busca", campo("string", "Parte do nome ou do telefone."));
		var periodo = campo("string", "Opcional: manha, tarde ou noite.");
		periodo.put("enum", List.of("manha", "tarde", "noite"));
		var horarios = new LinkedHashMap<String, Object>();
		horarios.put("servico_id", campo("integer", "Id do serviço."));
		horarios.put("recurso_id", campo("integer", "Opcional: id do profissional preferido."));
		horarios.put("a_partir_de", campo("string", "Opcional: data AAAA-MM-DD em que a busca começa (padrão: agora)."));
		horarios.put("periodo", periodo);
		var marcar = new LinkedHashMap<String, Object>();
		marcar.put("servico_id", campo("integer", "Id do serviço. Sem ele, informe titulo, duracao_min e recurso_id (compromisso livre)."));
		marcar.put("titulo", campo("string", "Só no compromisso livre: o que é."));
		marcar.put("duracao_min", campo("integer", "Só no compromisso livre: duração em minutos."));
		marcar.put("inicio", campo("string", "Início ISO 8601 (com fuso ou no horário da agenda)."));
		marcar.put("recurso_id", campo("integer", "Opcional: profissional (obrigatório no compromisso livre)."));
		var nome = campo("string", "Nome da pessoa (1 a 120 caracteres).");
		nome.put("minLength", 1);
		nome.put("maxLength", 120);
		marcar.put("nome", nome);
		marcar.put("telefone", campo("string", "Opcional: telefone com DDD."));
		marcar.put("conversa_id", campo("integer", "Opcional: id da conversa (de agenda_contatos) para ligar o compromisso a ela."));
		var remarcar = new LinkedHashMap<String, Object>();
		remarcar.put("compromisso_id", campo("integer", "Id do compromisso."));
		remarcar.put("novo_inicio", campo("string", "Novo início ISO 8601."));
		remarcar.put("recurso_id", campo("integer", "Opcional: id do profissional."));
		var id = new LinkedHashMap<String, Object>();
		id.put("compromisso_id", campo("integer", "Id do compromisso."));
		var bloquear = new LinkedHashMap<String, Object>();
		bloquear.put("inicio", campo("string", "Início ISO 8601."));
		bloquear.put("fim", campo("string", "Fim ISO 8601."));
		bloquear.put("recurso_id", campo("integer", "Opcional: só este profissional, sala ou aparelho (sem ele, a agenda inteira)."));
		bloquear.put("motivo", campo("string", "Motivo curto (até 80 caracteres), sem assunto de saúde."));
		var situacao = new LinkedHashMap<String, Object>();
		situacao.put("compromisso_id", campo("integer", "Id do compromisso."));
		var qual = campo("string", "atendido ou faltou.");
		qual.put("enum", List.of("atendido", "faltou"));
		situacao.put("situacao", qual);
		var lista = new LinkedHashMap<String, Object>();
		lista.put("conversa_id", campo("integer", "Id da conversa (de agenda_contatos) de quem espera."));
		lista.put("servico_id", campo("integer", "Id do serviço."));
		lista.put("recurso_id", campo("integer", "Opcional: profissional preferido."));
		lista.put("dias", campo("array", "Opcional: dias aceitos (seg, ter, qua, qui, sex, sab, dom)."));
		lista.put("periodos", campo("array", "Opcional: períodos aceitos (manha, tarde, noite)."));
		lista.put("sair", campo("boolean", "true para tirar a pessoa da lista deste serviço."));
		var recado = new LinkedHashMap<String, Object>();
		var doRecado = campo("string", "O texto que os clientes vão receber (1 a 500 caracteres); {nome} vira o primeiro nome. Nunca assunto de saúde.");
		doRecado.put("minLength", 1);
		doRecado.put("maxLength", RecadosDaAgenda.MAXIMO_DO_TEXTO);
		recado.put("texto", doRecado);
		recado.put("data", campo("string", "Dia AAAA-MM-DD dos compromissos avisados."));
		recado.put("periodo", periodo);
		recado.put("recurso_id", campo("integer", "Opcional: só quem é atendido por este profissional, sala ou aparelho."));
		var quais = campo("array", "Opcional: só estes compromissos do dia (ids de agenda_do_dia).");
		quais.put("items", Map.of("type", "integer"));
		recado.put("compromisso_ids", quais);
		var responder = new LinkedHashMap<String, Object>();
		var texto = campo("string", "A resposta ao grupo, curta (1 a 600 caracteres).");
		texto.put("minLength", 1);
		texto.put("maxLength", 600);
		responder.put("texto", texto);
		responder.put("pergunta", campo("boolean", "true se você está perguntando algo à equipe antes de agir."));
		responder.put("ignorar",
				campo("boolean", "true só quando a mensagem do grupo não é um pedido para a agenda: nada é enviado. Nos demais casos não informe."));
		return List.of(
				definicao(DO_DIA, "Os compromissos não cancelados de um dia, com id, hora, nome, serviço, quem atende e situação.", doDia, List.of("data")),
				definicao(CONTATOS, "Procura até 5 conversas do número por nome ou telefone (para ligar um compromisso a uma pessoa).", contatos,
						List.of("busca")),
				definicao(HORARIOS, "Consulta os horários livres de um serviço. A equipe pode marcar fora desta lista, mas ela é a sugestão do sistema.",
						horarios,
						List.of("servico_id")),
				definicao(MARCAR, "Marca um compromisso. Se o horário estiver ocupado, devolve horario_ocupado: encaixe só pelo painel.", marcar,
						List.of("inicio", "nome")),
				definicao(REMARCAR, "Remarca um compromisso para outro horário.", remarcar, List.of("compromisso_id", "novo_inicio")),
				definicao(CANCELAR, "Cancela um compromisso.", id, List.of("compromisso_id")),
				definicao(APROVAR, "Aprova um compromisso pendente de aprovação.", id, List.of("compromisso_id")),
				definicao(BLOQUEAR, "Bloqueia um período da agenda inteira ou de um recurso. Devolve quantos compromissos há no período.", bloquear,
						List.of("inicio", "fim", "motivo")),
				definicao(SITUACAO, "Registra que o compromisso foi atendido ou que a pessoa faltou.", situacao, List.of("compromisso_id", "situacao")),
				definicao(LISTA_DE_ESPERA, "Põe uma conversa na lista de espera de um serviço (ou a tira, com sair), para ser avisada se um horário abrir.",
						lista,
						List.of("conversa_id", "servico_id")),
				definicao(RECADO,
						"Prepara um recado aos clientes com compromisso num dia. O sistema mostra o texto e quem recebe e só envia depois que a pessoa confirmar; você não envia nem confirma.",
						recado, List.of("texto", "data")),
				definicao(RESPONDER,
						"Termina o pedido. Sem escrita nenhuma, escreva a resposta; depois de uma escrita, o sistema mostra o que foi feito. Com pergunta = true, a equipe responde citando a sua mensagem.",
						responder, List.of("texto", "pergunta")));
	}

	// --- a execução ---

	/** Executa a ferramenta (que não seja {@code responder}). Nunca lança: o que não é de domínio vira {@code ferramenta_indisponivel} (só a classe da exceção vai ao log). */
	Resultado executar(Contexto c, String nome, JsonNode entrada) {
		try {
			if (portao.valeParaEquipe(c.numeroId()).isEmpty()) {
				return Resultado.erro("ferramenta_indisponivel");
			}
			return switch (nome) {
				case DO_DIA -> doDia(c, entrada);
				case CONTATOS -> contatos(c, entrada);
				case HORARIOS -> horarios(c, entrada);
				case MARCAR -> marcar(c, entrada);
				case REMARCAR -> remarcar(c, entrada);
				case CANCELAR -> cancelar(c, entrada);
				case APROVAR -> aprovar(c, entrada);
				case BLOQUEAR -> bloquear(c, entrada);
				case SITUACAO -> situacao(c, entrada);
				case LISTA_DE_ESPERA -> listaDeEspera(c, entrada);
				case RECADO -> recado(c, entrada);
				default -> Resultado.erro("ferramenta_indisponivel");
			};
		}
		catch (ArgumentoInvalido | ErrosDeValidacao invalido) {
			return Resultado.erro("argumentos_invalidos");
		}
		catch (ErroDaAgenda erro) {
			return deDominio(erro, c);
		}
		catch (RuntimeException falha) {
			log.error("Agenda pelo grupo: falha na ferramenta {} (número {}, {})", nome, c.numeroId(), falha.getClass().getSimpleName());
			return Resultado.erro("ferramenta_indisponivel");
		}
	}

	private Resultado deDominio(ErroDaAgenda erro, Contexto c) {
		String codigo = erro.codigo();
		if (!CODIGOS_DE_DOMINIO.contains(codigo)) {
			return Resultado.erro("ferramenta_indisponivel");
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("erro", codigo);
		if ("horario_ocupado".equals(codigo)) {
			ZoneId fuso = ZoneId.of(c.agenda().fuso());
			var conflitos = new ArrayList<Map<String, Object>>();
			erro.conflitos().stream().limit(3).forEach(k -> {
				var m = new LinkedHashMap<String, Object>();
				m.put("compromisso_id", k.compromissoId());
				m.put("horario", TextosDoGrupo.periodo(k.inicio(), k.fim(), fuso));
				m.put("nome_do_contato", nomeSeguro(k.contatoNome()));
				m.put("servico", k.servicoNome());
				m.put("recurso", k.recursoNome());
				conflitos.add(m);
			});
			saida.put("conflitos", conflitos);
			saida.put("dica", "Para encaixar, use o painel. Diga isso à equipe.");
			if (!erro.alternativas().isEmpty()) {
				saida.put("alternativas", opcoes(c, erro.alternativas().stream().limit(5).toList()));
			}
		}
		if ("transicao_invalida".equals(codigo)) {
			saida.put("dica",
					"Não dá para fazer isso agora: o compromisso já está marcado ou foi encerrado (por exemplo, a oferta da lista de espera já foi aceita). Se for cancelar, use o painel. Diga isso à equipe.");
		}
		if ("horario_ocupado".equals(codigo) && !erro.conflitos().isEmpty()) {
			var k = erro.conflitos().getFirst();
			String linha = "⚠️ Horário ocupado (" + nomeSeguro(k.contatoNome()) + " · "
					+ TextosDoGrupo.periodo(k.inicio(), k.fim(), ZoneId.of(c.agenda().fuso()))
					+ "). Para encaixar, use o painel.";
			return Resultado.comLinha(saida, linha, Resultado.Linha.RECUSA);
		}
		return Resultado.ok(saida);
	}

	private List<Map<String, Object>> opcoes(Contexto c, List<Opcao> lista) {
		ZoneId fuso = ZoneId.of(c.agenda().fuso());
		var saida = new ArrayList<Map<String, Object>>();
		for (Opcao o : lista) {
			var m = new LinkedHashMap<String, Object>();
			m.put("inicio", o.inicio().atZone(fuso).toOffsetDateTime().toString());
			o.recursos().stream().filter(r -> r.tipo() == Tipo.PROFISSIONAL).findFirst().ifPresent(r -> m.put("recurso_id", r.id()));
			m.put("texto", o.texto());
			saida.add(m);
		}
		return saida;
	}

	/** O recurso informado não é desta agenda (de outro cliente, de outra agenda ou inexistente)? Nunca se consulta nem se escreve com ele. */
	private boolean recursoDesconhecido(@Nullable Long recurso) {
		return recurso != null && consultas.configuracao().recursos().stream().noneMatch(r -> recurso.equals(r.recurso().id()));
	}

	private static @Nullable Map<Tipo, Long> recurso(@Nullable Long id) {
		return id == null ? null : Map.of(Tipo.PROFISSIONAL, id);
	}

	private static @Nullable String profissional(Compromisso c) {
		return c.recursos().stream().filter(r -> r.tipo() == Tipo.PROFISSIONAL).map(RecursoEscolhido::nome).findFirst().orElse(null);
	}

	private static String quemAtende(Compromisso c) {
		return String.join(", ", c.recursos().stream().map(RecursoEscolhido::nome).toList());
	}

	/** O compromisso da agenda do número; de outra agenda ou de outro cliente: {@code nao_encontrado}. */
	private CompromissoVisto doCompromisso(Contexto c, long id) {
		CompromissoVisto v = consultas.compromisso(id);
		if (v.compromisso().agendaId() != c.agenda().agendaId()) {
			throw new ErroDaAgenda("nao_encontrado");
		}
		return v;
	}

	private String linhaDe(String marca, Compromisso c, @Nullable String servico, ZoneId fuso) {
		String titulo = servico == null || servico.isBlank() ? c.titulo() : servico;
		return marca + " " + TextosDoGrupo.compromisso(nomeSeguro(c.contatoNome()), c.inicio(), fuso, titulo, profissional(c));
	}

	// --- agenda_do_dia ---

	private Resultado doDia(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("data", "recurso_id"));
		LocalDate data = LeituraDaEntrada.data(entrada, "data");
		Long recurso = LeituraDaEntrada.inteiroOpcional(entrada, "recurso_id");
		if (recursoDesconhecido(recurso)) {
			return Resultado.erro("nao_encontrado");
		}
		ZoneId fuso = ZoneId.of(c.agenda().fuso());
		List<CompromissoVisto> dia = consultas.compromissos(data, data, recurso, false);
		var pedidas = consultas.confirmacoesPedidas(dia.stream().map(v -> v.compromisso().id()).toList());
		var itens = new ArrayList<Map<String, Object>>();
		var linhas = new ArrayList<String>();
		for (CompromissoVisto v : dia) {
			Compromisso k = v.compromisso();
			if (itens.size() < MAXIMO_DO_DIA) {
				var m = new LinkedHashMap<String, Object>();
				m.put("compromisso_id", k.id());
				m.put("hora", TextosDoGrupo.horario(k.inicio(), fuso).substring(10));
				m.put("nome_do_contato", nomeSeguro(k.contatoNome()));
				m.put("servico", v.servicoNome() == null ? k.titulo() : v.servicoNome());
				m.put("quem_atende", quemAtende(k));
				m.put("situacao", k.situacao().valor());
				m.put("confirmacao_pedida", pedidas.containsKey(k.id()));
				itens.add(m);
			}
			String servico = v.servicoNome() == null ? k.titulo() : v.servicoNome();
			String quem = quemAtende(k);
			String hora = TextosDoGrupo.horario(k.inicio(), fuso).substring(10);
			String sufixo = k.situacao() == Situacao.PENDENTE ? " (pendente)" : k.situacao() == Situacao.CONFIRMADO ? " ✓" : "";
			linhas.add(hora + " " + nomeSeguro(k.contatoNome()) + (servico.isBlank() ? "" : " · " + servico) + (quem.isEmpty() ? "" : " · " + quem) + sufixo);
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("compromissos", itens);
		return Resultado.comLinha(saida, TextosDoGrupo.listaDoDia(TextosDoGrupo.dia(data), linhas), Resultado.Linha.LISTAGEM);
	}

	// --- agenda_contatos ---

	/** Nome vindo de contato é dado não confiável: sem controle nem quebra de linha, até 60 caracteres. Vai ao modelo só como valor de campo JSON, nunca em texto livre. */
	static String nomeSeguro(@Nullable String nome) {
		if (nome == null) {
			return "";
		}
		String limpo = nome.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}\\p{Cf}]+", " ").replaceAll(" +", " ").strip();
		return limpo.codePointCount(0, limpo.length()) <= 60 ? limpo : limpo.substring(0, limpo.offsetByCodePoints(0, 60));
	}

	private static String chave(String texto) {
		return ACENTOS.matcher(Normalizer.normalize(texto, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
	}

	private Resultado contatos(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("busca"));
		String busca = LeituraDaEntrada.texto(entrada, "busca").strip();
		if (busca.isEmpty() || busca.codePointCount(0, busca.length()) > 60) {
			throw new ArgumentoInvalido();
		}
		String chaveDaBusca = chave(busca);
		String digitos = busca.replaceAll("[^0-9]", "");
		var achados = new ArrayList<Map<String, Object>>();
		var linhas = jdbc.sql(
				"SELECT id, apelido, jid FROM conversa WHERE numero_id = ? AND tipo_jid = 'individual' ORDER BY ultima_mensagem_em DESC NULLS LAST, id DESC LIMIT 1000")
				.param(c.numeroId()).query((rs, i) -> new String[]{String.valueOf(rs.getLong("id")), rs.getString("apelido"), rs.getString("jid")}).list();
		for (String[] l : linhas) {
			String telefone = Jids.telefoneDoJid(l[2]);
			boolean pelaNome = l[1] != null && chave(l[1]).contains(chaveDaBusca);
			boolean peloTelefone = telefone != null && digitos.length() >= 3 && telefone.contains(digitos);
			if (!pelaNome && !peloTelefone) {
				continue;
			}
			var m = new LinkedHashMap<String, Object>();
			m.put("conversa_id", Long.parseLong(l[0]));
			m.put("nome_do_contato", nomeSeguro(l[1]));
			m.put("telefone", telefone == null ? "" : "…" + telefone.substring(Math.max(0, telefone.length() - 4)));
			achados.add(m);
			if (achados.size() == MAXIMO_DE_CONTATOS) {
				break;
			}
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("contatos", achados);
		return Resultado.ok(saida);
	}

	// --- agenda_horarios ---

	private Resultado horarios(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("servico_id", "recurso_id", "a_partir_de", "periodo"));
		long servicoId = LeituraDaEntrada.inteiro(entrada, "servico_id");
		Long recurso = LeituraDaEntrada.inteiroOpcional(entrada, "recurso_id");
		if (recursoDesconhecido(recurso)) {
			return Resultado.erro("nao_encontrado");
		}
		Periodo periodo = periodoOpcional(entrada);
		ZoneId fuso = ZoneId.of(c.agenda().fuso());
		Instant agora = relogio.instant();
		Instant de = agora;
		if (entrada.get("a_partir_de") != null && !entrada.get("a_partir_de").isNull()) {
			Instant comeco = LeituraDaEntrada.data(entrada, "a_partir_de").atStartOfDay(fuso).toInstant();
			de = comeco.isAfter(agora) ? comeco : agora;
		}
		ServicoParaIa servico = consultas.servicosParaIa().stream().filter(s -> s.id() == servicoId).findFirst().orElse(null);
		if (servico == null) {
			return Resultado.erro("nao_encontrado");
		}
		if (recurso != null && !servico.profissionalIds().contains(recurso)) {
			return Resultado.erro("recurso_invalido");
		}
		List<Opcao> livres = motor
				.horariosLivres(new ConsultaDeHorarios(c.agenda().agendaId(), servicoId, de, de.plus(BUSCA), recurso, periodo, c.agenda().ofertas()));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("opcoes", opcoes(c, livres));
		return Resultado.ok(saida);
	}

	// --- agenda_marcar ---

	private Resultado marcar(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("servico_id", "titulo", "duracao_min", "inicio", "recurso_id", "nome", "telefone", "conversa_id"));
		ZoneId fuso = ZoneId.of(c.agenda().fuso());
		Long servicoId = LeituraDaEntrada.inteiroOpcional(entrada, "servico_id");
		Instant inicio = LeituraDaEntrada.instante(entrada, "inicio", fuso);
		Long recurso = LeituraDaEntrada.inteiroOpcional(entrada, "recurso_id");
		if (recursoDesconhecido(recurso)) {
			return Resultado.erro("nao_encontrado");
		}
		String nome = LeituraDaEntrada.texto(entrada, "nome").strip();
		if (nome.isEmpty() || nome.codePointCount(0, nome.length()) > 120) {
			throw new ArgumentoInvalido();
		}
		String telefoneBruto = LeituraDaEntrada.textoOpcional(entrada, "telefone");
		String telefone = telefoneBruto == null ? null : telefoneBruto.replaceAll("[^0-9]", "");
		if (telefone != null && !telefone.matches("[0-9]{8,20}")) {
			throw new ArgumentoInvalido();
		}
		Long conversaId = LeituraDaEntrada.inteiroOpcional(entrada, "conversa_id");
		if (conversaId != null && !consultas.conversaDaAgenda(conversaId)) {
			return Resultado.erro("nao_encontrado");
		}
		String titulo = null;
		Instant fim = null;
		if (servicoId == null) {
			titulo = LeituraDaEntrada.texto(entrada, "titulo").strip();
			Long duracao = LeituraDaEntrada.inteiroOpcional(entrada, "duracao_min");
			if (titulo.isEmpty() || duracao == null || duracao > 24 * 60 || recurso == null) {
				throw new ArgumentoInvalido();
			}
			fim = inicio.plus(Duration.ofMinutes(duracao));
		}
		else if (entrada.get("titulo") != null || entrada.get("duracao_min") != null) {
			throw new ArgumentoInvalido();
		}
		var pedido = new PedidoDeMarcacao(c.agenda().agendaId(), servicoId, titulo, inicio, fim, recurso(recurso),
				new PedidoDeMarcacao.Contato(conversaId, nome, telefone), Origem.GRUPO, false, false, "", null, Autor.grupo());
		Compromisso k = operacoes.marcar(pedido);
		String servico = consultas.compromisso(k.id()).servicoNome();
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("compromisso_id", k.id());
		saida.put("texto", consultas.textoDoCompromisso(k));
		String marca = k.situacao() == Situacao.PENDENTE ? "⏳ Reservado (aguarda aprovação):" : "✅ Marcado:";
		return Resultado.comLinha(saida, linhaDe(marca, k, servico, fuso), Resultado.Linha.ESCRITA);
	}

	// --- agenda_remarcar, cancelar, aprovar e situacao ---

	private Resultado remarcar(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("compromisso_id", "novo_inicio", "recurso_id"));
		ZoneId fuso = ZoneId.of(c.agenda().fuso());
		long id = LeituraDaEntrada.inteiro(entrada, "compromisso_id");
		Instant novo = LeituraDaEntrada.instante(entrada, "novo_inicio", fuso);
		Long recurso = LeituraDaEntrada.inteiroOpcional(entrada, "recurso_id");
		if (recursoDesconhecido(recurso)) {
			return Resultado.erro("nao_encontrado");
		}
		CompromissoVisto antes = doCompromisso(c, id);
		Compromisso depois = operacoes.remarcar(id, novo, recurso(recurso), false, Autor.grupo());
		return comAviso(escreveu("🔁 Remarcado:", depois, antes.servicoNome(), fuso), RecadosDaAgenda.REMARCADO, depois.id());
	}

	private Resultado cancelar(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("compromisso_id"));
		ZoneId fuso = ZoneId.of(c.agenda().fuso());
		CompromissoVisto antes = doCompromisso(c, LeituraDaEntrada.inteiro(entrada, "compromisso_id"));
		Compromisso depois = operacoes.cancelar(antes.compromisso().id(), Autor.grupo());
		return comAviso(escreveu("❌ Cancelado:", depois, antes.servicoNome(), fuso), RecadosDaAgenda.CANCELADO, depois.id());
	}

	private Resultado aprovar(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("compromisso_id"));
		ZoneId fuso = ZoneId.of(c.agenda().fuso());
		CompromissoVisto antes = doCompromisso(c, LeituraDaEntrada.inteiro(entrada, "compromisso_id"));
		Compromisso depois = operacoes.aprovar(antes.compromisso().id(), Autor.grupo());
		return escreveu("👍 Aprovado:", depois, antes.servicoNome(), fuso);
	}

	private Resultado situacao(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("compromisso_id", "situacao"));
		ZoneId fuso = ZoneId.of(c.agenda().fuso());
		long id = LeituraDaEntrada.inteiro(entrada, "compromisso_id");
		String qual = LeituraDaEntrada.texto(entrada, "situacao");
		if (!"atendido".equals(qual) && !"faltou".equals(qual)) {
			throw new ArgumentoInvalido();
		}
		CompromissoVisto antes = doCompromisso(c, id);
		boolean faltou = "faltou".equals(qual);
		Compromisso depois = faltou ? operacoes.marcarFalta(id, Autor.grupo()) : operacoes.marcarAtendido(id, Autor.grupo());
		return escreveu(faltou ? "🚫 Faltou:" : "✔️ Atendido:", depois, antes.servicoNome(), fuso);
	}

	private Resultado escreveu(String marca, Compromisso depois, @Nullable String servico, ZoneId fuso) {
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("compromisso_id", depois.id());
		saida.put("texto", consultas.textoDoCompromisso(depois));
		return Resultado.comLinha(saida, linhaDe(marca, depois, servico, fuso), Resultado.Linha.ESCRITA);
	}

	private static Resultado comAviso(Resultado r, String tipo, long compromissoId) {
		return new Resultado(r.conteudo(), r.erroDeUso(), r.linha(), r.tipoDaLinha(), null, new RecadosDaAgenda.Aviso(tipo, compromissoId));
	}

	// --- agenda_recado ---

	private Resultado recado(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("texto", "data", "periodo", "recurso_id", "compromisso_ids"));
		String texto = LeituraDaEntrada.texto(entrada, "texto").strip();
		LocalDate data = LeituraDaEntrada.data(entrada, "data");
		Long recurso = LeituraDaEntrada.inteiroOpcional(entrada, "recurso_id");
		if (recursoDesconhecido(recurso)) {
			return Resultado.erro("nao_encontrado");
		}
		Periodo periodo = periodoOpcional(entrada);
		Set<Long> ids = null;
		JsonNode lista = entrada.get("compromisso_ids");
		if (lista != null && !lista.isNull()) {
			if (!lista.isArray() || lista.isEmpty() || lista.size() > MAXIMO_DO_DIA) {
				throw new ArgumentoInvalido();
			}
			ids = new java.util.LinkedHashSet<>();
			for (JsonNode item : lista) {
				if (!item.isIntegralNumber() || item.asLong() < 1) {
					throw new ArgumentoInvalido();
				}
				ids.add(item.asLong());
			}
		}
		String problema = RecadosDaAgenda.problemaDoTexto(texto);
		if ("recado_sensivel".equals(problema)) {
			return Resultado.comLinha(new LinkedHashMap<>(Map.of("erro", problema)),
					"Não envio recado com assunto de saúde ou dado sensível. Reescreva sem isso.", Resultado.Linha.RECUSA);
		}
		if (problema != null) {
			return Resultado.erro(problema);
		}
		var proposta = recados.recado(c.agenda(), texto, data, periodo, recurso, ids);
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		return new Resultado(saida, false, null, Resultado.Linha.NENHUMA, proposta, null);
	}

	private static @Nullable Periodo periodoOpcional(JsonNode entrada) {
		if (entrada.get("periodo") == null || entrada.get("periodo").isNull()) {
			return null;
		}
		return switch (LeituraDaEntrada.texto(entrada, "periodo")) {
			case "manha" -> Periodo.MANHA;
			case "tarde" -> Periodo.TARDE;
			case "noite" -> Periodo.NOITE;
			default -> throw new ArgumentoInvalido();
		};
	}

	// --- agenda_lista_de_espera ---

	private static final List<String> DIAS = List.of("seg", "ter", "qua", "qui", "sex", "sab", "dom");

	private static <T> Set<T> codigos(JsonNode entrada, String campo, java.util.function.Function<String, @Nullable T> traduz) {
		JsonNode v = entrada.get(campo);
		if (v == null || v.isNull()) {
			return Set.of();
		}
		if (!v.isArray() || v.size() > 7) {
			throw new ArgumentoInvalido();
		}
		var saida = new java.util.LinkedHashSet<T>();
		for (JsonNode item : v) {
			T t = item.isString() ? traduz.apply(item.asString()) : null;
			if (t == null) {
				throw new ArgumentoInvalido();
			}
			saida.add(t);
		}
		return saida;
	}

	private Resultado listaDeEspera(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("conversa_id", "servico_id", "recurso_id", "dias", "periodos", "sair"));
		long conversaId = LeituraDaEntrada.inteiro(entrada, "conversa_id");
		long servicoId = LeituraDaEntrada.inteiro(entrada, "servico_id");
		Long recurso = LeituraDaEntrada.inteiroOpcional(entrada, "recurso_id");
		if (recursoDesconhecido(recurso)) {
			return Resultado.erro("nao_encontrado");
		}
		Set<java.time.DayOfWeek> dias = codigos(entrada, "dias", k -> DIAS.indexOf(k) < 0 ? null : java.time.DayOfWeek.of(DIAS.indexOf(k) + 1));
		Set<Periodo> periodos = codigos(entrada, "periodos", k -> switch (k) {
			case "manha" -> Periodo.MANHA;
			case "tarde" -> Periodo.TARDE;
			case "noite" -> Periodo.NOITE;
			default -> null;
		});
		boolean sair = entrada.get("sair") != null && !entrada.get("sair").isNull() && LeituraDaEntrada.booleano(entrada, "sair");
		if (!c.agenda().listaDeEspera()) {
			return Resultado.erro("ferramenta_indisponivel");
		}
		if (!consultas.conversaDaAgenda(conversaId)) {
			return Resultado.erro("nao_encontrado");
		}
		var servico = consultas.servicosParaIa().stream().filter(sv -> sv.id() == servicoId).findFirst().orElse(null);
		if (servico == null) {
			return Resultado.erro("nao_encontrado");
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		if (sair) {
			var atual = espera.daConversa(conversaId, servicoId);
			if (atual.isEmpty()) {
				return Resultado.erro("nao_encontrado");
			}
			espera.sair(atual.get().id(), Autor.grupo());
			String linha = "➖ Saiu da lista de espera: " + nomeSeguro(atual.get().contatoNome()) + " · " + servico.nome();
			saida.put("texto", linha);
			return Resultado.comLinha(saida, linha, Resultado.Linha.ESCRITA);
		}
		var pedido = new PedidoDeEspera(c.agenda().agendaId(), servicoId, recurso, conversaId,
				dias.isEmpty() ? java.util.EnumSet.noneOf(java.time.DayOfWeek.class)
						: java.util.EnumSet.copyOf(dias),
				periodos.isEmpty() ? java.util.EnumSet.noneOf(Periodo.class) : java.util.EnumSet.copyOf(periodos), Origem.GRUPO);
		var nova = espera.entrar(pedido);
		String linha = "⏳ Na lista de espera: " + nomeSeguro(nova.contatoNome()) + " · " + servico.nome()
				+ (nova.preferencia().isBlank() ? "" : " (" + nova.preferencia() + ")");
		saida.put("texto", linha);
		return Resultado.comLinha(saida, linha, Resultado.Linha.ESCRITA);
	}

	// --- agenda_bloquear ---

	private Resultado bloquear(Contexto c, JsonNode entrada) {
		LeituraDaEntrada.soCampos(entrada, Set.of("inicio", "fim", "recurso_id", "motivo"));
		ZoneId fuso = ZoneId.of(c.agenda().fuso());
		Instant inicio = LeituraDaEntrada.instante(entrada, "inicio", fuso);
		Instant fim = LeituraDaEntrada.instante(entrada, "fim", fuso);
		Long recurso = LeituraDaEntrada.inteiroOpcional(entrada, "recurso_id");
		if (recursoDesconhecido(recurso)) {
			return Resultado.erro("nao_encontrado");
		}
		String motivo = LeituraDaEntrada.texto(entrada, "motivo").strip();
		var pedido = new PedidoDeBloqueio(c.agenda().agendaId(), recurso, inicio, fim, motivo, Autor.grupo());
		int noPeriodo = consultas.previaDoBloqueio(pedido).size();
		operacoes.bloquear(pedido);
		String nomeDoRecurso = null;
		if (recurso != null) {
			nomeDoRecurso = consultas.configuracao().recursos().stream().filter(r -> recurso.equals(r.recurso().id())).map(r -> r.recurso().nome()).findFirst()
					.orElse(null);
		}
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", true);
		saida.put("compromissos_no_periodo", noPeriodo);
		return Resultado.comLinha(saida, TextosDoGrupo.linhaDoBloqueio(TextosDoGrupo.periodo(inicio, fim, fuso), nomeDoRecurso, noPeriodo),
				Resultado.Linha.ESCRITA);
	}
}
