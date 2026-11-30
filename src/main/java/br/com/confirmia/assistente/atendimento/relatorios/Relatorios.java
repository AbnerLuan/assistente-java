package br.com.confirmia.assistente.atendimento.relatorios;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import br.com.confirmia.assistente.atendimento.indicadores.PeriodoDosIndicadores.Periodo;
import br.com.confirmia.assistente.atendimento.relatorios.infra.RepositorioDeRelatorios;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.cliente.PainelDoCliente;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Emitir, listar e abrir os relatórios do cliente do contexto (spec R, D3): o emitido é uma fotografia guardada, e abrir de novo devolve o mesmo número. O log da
 * emissão leva o cliente (pelo contexto do log), o tipo e o id, nunca os números (D12).
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.relatorios.ativo", havingValue = "true")
public class Relatorios {

	private static final Logger log = LoggerFactory.getLogger(Relatorios.class);
	private static final Locale PT_BR = Locale.of("pt", "BR");
	private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	/** O tipo do relatório de período livre emitido pela clínica ou pela equipe. */
	public static final String TIPO_PERIODO = "periodo";
	public static final String TIPO_MENSAL = "mensal";
	/** O "emitido por" das tarefas do sistema (os marcos e o mensal). */
	public static final String DO_SISTEMA = "sistema";

	/** Uma linha da lista. */
	@JsonPropertyOrder({"id", "tipo", "titulo", "desde", "ate", "emitido_em"})
	public record Item(long id, String tipo, String titulo, String desde, String ate, @JsonProperty("emitido_em") String emitidoEm) {
	}

	/** Quem aparece no topo: o nome do cliente e se há logo (o logo vem da rota da P3). */
	public record Identidade(@JsonProperty("nome_exibicao") String nomeExibicao, @JsonProperty("tem_logo") boolean temLogo) {
	}

	/** Um relatório inteiro: emitido ({@code id} e {@code emitido_em}) ou prévia ao vivo (os dois {@code null}, tipo {@code previa}). */
	@JsonPropertyOrder({"id", "tipo", "titulo", "desde", "ate", "emitido_em", "versao_do_calculo", "identidade", "conteudo"})
	public record Relatorio(@Nullable Long id, String tipo, String titulo, String desde, String ate, @JsonProperty("emitido_em") @Nullable String emitidoEm,
			@JsonProperty("versao_do_calculo") int versaoDoCalculo, Identidade identidade, ConteudoDoRelatorio conteudo) {
	}

	private final RepositorioDeRelatorios repositorio;
	private final CalculoDoRelatorio calculo;
	private final PainelDoCliente painel;
	private final JsonMapper json;
	private final Clock relogio;

	Relatorios(RepositorioDeRelatorios repositorio, CalculoDoRelatorio calculo, PainelDoCliente painel, JsonMapper json, Clock relogio) {
		this.repositorio = repositorio;
		this.calculo = calculo;
		this.painel = painel;
		this.json = json;
		this.relogio = relogio;
	}

	public CalculoDoRelatorio calculo() {
		return calculo;
	}

	public List<Item> listar() {
		return repositorio.listar().stream().map(r -> new Item(r.id(), r.tipo(), titulo(r.tipo(), r.desde(), r.ate()), r.desde().toString(), r.ate().toString(),
				r.emitidoEm().toString())).toList();
	}

	/** O conteúdo ao vivo de um período, sem gravar. */
	public Relatorio previa(Periodo periodo) {
		return previa(periodo, null);
	}

	/** A prévia de um número só (spec O, O7); {@code numeroId} nulo é a de todos os números do cliente. */
	public Relatorio previa(Periodo periodo, @Nullable Long numeroId) {
		var conteudo = calculo.montar(periodo, null, true, numeroId);
		return new Relatorio(null, "previa", "Prévia de " + intervalo(periodo.desde(), periodo.ate()), periodo.desde().toString(), periodo.ate().toString(),
				null,
				CalculoDoRelatorio.VERSAO_DO_CALCULO, identidade(), conteudo);
	}

	/** Emite o relatório de período livre pedido pela clínica ou pela equipe (D6): sempre grava, mesmo repetido. */
	public Relatorio emitirPeriodo(Periodo periodo, String emitidoPor) {
		long id = emitir(TIPO_PERIODO, periodo, null, emitidoPor).orElseThrow(() -> new IllegalStateException("O relatório de período não tem índice único"));
		return abrir(id).orElseThrow();
	}

	/**
	 * Emite um relatório (marco ou mensal) do cliente do contexto; vazio se já existe (idempotente pelo índice único da V21). O conteúdo é calculado antes do
	 * {@code INSERT}: duas instâncias ao mesmo tempo calculam as duas e só uma grava.
	 */
	public Optional<Long> emitir(String tipo, Periodo periodo, @Nullable String abertura, String emitidoPor) {
		ConteudoDoRelatorio conteudo = calculo.montar(periodo, abertura, Marco.DIA_20.tipo().equals(tipo));
		Optional<Long> id = repositorio.inserir(tipo, periodo.desde(), periodo.ate(), escrever(conteudo), CalculoDoRelatorio.VERSAO_DO_CALCULO,
				OffsetDateTime.now(relogio), emitidoPor);
		id.ifPresent(novo -> log.info("Relatório {} emitido (id {})", tipo, novo));
		return id;
	}

	public Optional<Relatorio> abrir(long id) {
		return repositorio.porId(id).map(r -> new Relatorio(r.id(), r.tipo(), titulo(r.tipo(), r.desde(), r.ate()), r.desde().toString(), r.ate().toString(),
				r.emitidoEm().toString(), r.versaoDoCalculo(), identidade(), ler(r.conteudoJson())));
	}

	private Identidade identidade() {
		var cliente = painel.identidade();
		String nome = cliente.nomeExibicao() != null ? cliente.nomeExibicao() : cliente.nome();
		return new Identidade(nome, cliente.temLogo());
	}

	/** Os títulos da lista (D5 e R4): "Dia 3 do teste", "Relatório de dezembro de 2026" e, no período livre, as datas. */
	static String titulo(String tipo, LocalDate desde, LocalDate ate) {
		for (Marco marco : Marco.values()) {
			if (marco.tipo().equals(tipo)) {
				return marco.titulo();
			}
		}
		if (TIPO_MENSAL.equals(tipo)) {
			return "Relatório de " + desde.getMonth().getDisplayName(TextStyle.FULL, PT_BR) + " de " + desde.getYear();
		}
		return "Período de " + intervalo(desde, ate);
	}

	private static String intervalo(LocalDate desde, LocalDate ate) {
		return DIA.format(desde) + " a " + DIA.format(ate);
	}

	private String escrever(ConteudoDoRelatorio conteudo) {
		try {
			return json.writeValueAsString(conteudo);
		}
		catch (JacksonException erro) {
			throw new IllegalStateException("Não foi possível guardar o relatório", erro);
		}
	}

	private ConteudoDoRelatorio ler(String texto) {
		try {
			return json.readValue(texto, ConteudoDoRelatorio.class);
		}
		catch (JacksonException erro) {
			throw new ErroHttp(500, "Relatório guardado ilegível");
		}
	}
}
