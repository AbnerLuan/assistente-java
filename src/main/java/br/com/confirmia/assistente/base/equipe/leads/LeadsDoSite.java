package br.com.confirmia.assistente.base.equipe.leads;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.email.CotaDeEmail;
import br.com.confirmia.assistente.base.email.EnvioDeEmail;
import br.com.confirmia.assistente.base.email.ModelosDeEmail;
import br.com.confirmia.assistente.base.equipe.RepositorioDaEquipe;
import br.com.confirmia.assistente.base.equipe.provisionamento.LimitesDeTaxa;
import br.com.confirmia.assistente.base.equipe.provisionamento.PropriedadesDaConta;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;

/**
 * Os leads do site (spec LD, D2, D4, D9): a gravação do formulário público (limites de taxa, depois a gravação ou a atualização numa transação, depois o aviso à equipe) e o trabalho
 * da equipe sobre eles (lista, mudança de status e nota, abrir a conversa, cadastro à mão e apagar). Roda sempre na camada da equipe. Nenhum nome, número ou IP vai para o log: o log diz
 * só {@code lead gravado id=N} ou {@code lead atualizado id=N}.
 */
@Component
public class LeadsDoSite {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	/** D9: o mesmo número dentro desta janela, desde a última atualização, é o mesmo lead. */
	private static final Duration JANELA_DO_MESMO_LEAD = Duration.ofHours(24);
	public static final int POR_PAGINA = 50;
	private static final java.util.regex.Pattern ESPACOS = java.util.regex.Pattern.compile("\\s+");
	/** D8, P8: a retenção, em meses desde a última atualização. */
	public static final int RETENCAO_EM_MESES = 12;

	/** A lista: os filtros ({@code status} vazio = todos, {@code dias} nulo = tudo), a página (de 1) e a contagem dos novos para o menu. */
	public record Pagina(List<Lead> leads, long total, int pagina, long novos) {
	}

	/** O que o PATCH muda: cada campo só vale se foi informado (o JSON pode trazer {@code null} para limpar a nota). */
	public record Alteracao(@Nullable String status, boolean motivoInformado, @Nullable String motivoPerda, boolean notaInformada, @Nullable String nota) {
	}

	private final RepositorioDeLeads repositorio;
	private final LimitesDeTaxa limites;
	private final EnvioDeEmail envio;
	private final PropriedadesDaConta conta;
	private final TransactionTemplate transacao;
	private final Clock relogio;
	private final RepositorioDaEquipe equipe;

	LeadsDoSite(RepositorioDeLeads repositorio, LimitesDeTaxa limites, EnvioDeEmail envio, PropriedadesDaConta conta, TransactionTemplate transacao,
			Clock relogio, RepositorioDaEquipe equipe) {
		this.equipe = equipe;
		this.repositorio = repositorio;
		this.limites = limites;
		this.envio = envio;
		this.conta = conta;
		this.transacao = transacao;
		this.relogio = relogio;
	}

	// --- o formulário do site ---

	/**
	 * O pedido público já validado. Passou dos limites (IP por hora, número por dia e total do dia), grava ou atualiza (D9) e, se criou, avisa a equipe em segundo plano. Estourou um
	 * limite: não grava e não diz nada a quem chamou (a rota responde {@code 202} igual). O total do dia que estoura manda um e-mail à equipe por dia.
	 */
	public void receber(PedidoDeLead pedido, @Nullable String ip) {
		if (!limites.leadPorIp(ip == null ? "?" : ip) || !limites.leadPorNumero(pedido.whatsapp())) {
			return;
		}
		// O total do dia por último: um IP só não esgota o total de todos antes de bater nos limites dele
		if (!limites.leadNoDia()) {
			avisarOLimiteDoDia();
			return;
		}
		var resultado = ContextoDoCliente.naCamadaDaEquipe(() -> transacao.execute(status -> gravarOuAtualizar(pedido)));
		if (resultado == null) {
			return;
		}
		if (resultado.criado()) {
			LOG.info("lead gravado id={}", resultado.id());
			if (limites.leadAviso()) {
				avisarOLeadNovo(resultado.id(), pedido);
			}
		}
		else {
			LOG.info("lead atualizado id={}", resultado.id());
		}
	}

	private record Resultado(long id, boolean criado) {
	}

	private Resultado gravarOuAtualizar(PedidoDeLead pedido) {
		OffsetDateTime agora = OffsetDateTime.now(relogio);
		repositorio.travarONumero(pedido.whatsapp());
		Optional<Lead> anterior = repositorio.maisRecenteDoNumero(pedido.whatsapp());
		if (anterior.isPresent() && mesmoLead(anterior.get(), agora)) {
			repositorio.reenviar(anterior.get().id(), pedido, agora);
			return new Resultado(anterior.get().id(), false);
		}
		return new Resultado(repositorio.inserir(pedido, null, agora), true);
	}

	/** D9: dentro de 24 h do último envio pelo site (não da atualização da equipe) é o mesmo lead; depois, só se ainda está em andamento ({@code novo} ou {@code em_contato}). */
	private static boolean mesmoLead(Lead anterior, OffsetDateTime agora) {
		if (anterior.ultimoEnvioEm().isAfter(agora.minus(JANELA_DO_MESMO_LEAD))) {
			return true;
		}
		return Lead.NOVO.equals(anterior.status()) || Lead.EM_CONTATO.equals(anterior.status());
	}

	private void avisarOLeadNovo(long id, PedidoDeLead pedido) {
		String tela = conta.enderecoPublico() + "/admin/equipe/leads";
		envio.avisarAEquipeEmSegundoPlano(para -> ModelosDeEmail.leadNovo(para, id, pedido.nome(), PedidoDeLead.rotuloDoNicho(pedido.nicho()),
				PedidoDeLead.rotuloDoVolume(pedido.volume()), tela), CotaDeEmail.Classe.LEAD);
	}

	/** O total diário estourou (P5): um aviso por dia à equipe, marcado no banco; sem endereço, carteiro ou cota, não manda nada. */
	private void avisarOLimiteDoDia() {
		String dia = LocalDate.now(relogio).toString();
		if (limites.marcarAviso("limite-leads:" + dia)) {
			envio.avisarAEquipeEmSegundoPlano(para -> ModelosDeEmail.limiteDeLeads(para, dia, limites.leadsPorDia()));
		}
	}

	// --- a tela da equipe ---

	/** Só o primeiro nome de quem da equipe está logado: é o que assina a mensagem sugerida ("Aqui é Juliana, da Deu Retorno"). */
	public String primeiroNomeDoMembro(long membroId, String login) {
		String nome = equipe.porId(membroId).map(m -> m.nome()).orElse(login);
		String primeiro = ESPACOS.splitAsStream(nome.strip()).findFirst().orElse("");
		return primeiro.isEmpty() ? "da equipe" : primeiro;
	}

	public Pagina listar(List<String> status, @Nullable String nicho, @Nullable Integer dias, @Nullable String busca, int pagina) {
		OffsetDateTime desde = dias == null ? null : OffsetDateTime.now(relogio).minusDays(dias);
		var filtro = new RepositorioDeLeads.Filtro(status, nicho, desde, busca);
		return ContextoDoCliente
				.naCamadaDaEquipe(() -> new Pagina(repositorio.listar(filtro, POR_PAGINA, (pagina - 1) * POR_PAGINA), repositorio.contar(filtro), pagina,
						repositorio.novos()));
	}

	public Lead cadastrarAMao(PedidoDeLead pedido, long membroId) {
		OffsetDateTime agora = OffsetDateTime.now(relogio);
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			long id = repositorio.inserir(pedido, membroId, agora);
			LOG.info("lead gravado id={}", id);
			return repositorio.porId(id).orElseThrow();
		});
	}

	public Lead alterar(long id, Alteracao mudanca, long membroId) {
		OffsetDateTime agora = OffsetDateTime.now(relogio);
		return ContextoDoCliente.naCamadaDaEquipe(() -> Objects.requireNonNull(transacao.execute(status -> {
			Lead lead = repositorio.travar(id).orElseThrow(LeadsDoSite::naoEncontrado);
			String novoStatus = mudanca.status() != null ? mudanca.status() : lead.status();
			String motivo = mudanca.motivoInformado() ? mudanca.motivoPerda() : lead.motivoPerda();
			if (Lead.PERDIDO.equals(novoStatus)) {
				if (motivo == null) {
					var erros = new Erros();
					erros.adicionar(Pydantic.loc("body", "motivo_perda"), "Value error, informe o motivo da perda");
					erros.lancarSeHouver();
				}
			}
			else {
				motivo = null;
			}
			String nota = mudanca.notaInformada() ? mudanca.nota() : lead.nota();
			OffsetDateTime primeiroContato = lead.primeiroContatoEm();
			if (primeiroContato == null && Lead.NOVO.equals(lead.status()) && !Lead.NOVO.equals(novoStatus)) {
				primeiroContato = agora;
			}
			repositorio.gravarMudanca(id, novoStatus, motivo, nota, primeiroContato, membroId, agora);
			return repositorio.porId(id).orElseThrow();
		})));
	}

	/** Abrir a conversa: se o lead está {@code novo}, passa a {@code em_contato} (com o primeiro contato); nos outros status nada muda. Devolve o lead já como ficou. */
	public Lead abrirConversa(long id, long membroId) {
		OffsetDateTime agora = OffsetDateTime.now(relogio);
		return ContextoDoCliente.naCamadaDaEquipe(() -> Objects.requireNonNull(transacao.execute(status -> {
			Lead lead = repositorio.travar(id).orElseThrow(LeadsDoSite::naoEncontrado);
			if (Lead.NOVO.equals(lead.status())) {
				repositorio.gravarMudanca(id, Lead.EM_CONTATO, null, lead.nota(), lead.primeiroContatoEm() == null ? agora : lead.primeiroContatoEm(), membroId,
						agora);
			}
			return repositorio.porId(id).orElseThrow();
		})));
	}

	public void apagar(long id) {
		boolean apagou = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.apagar(id));
		if (!apagou) {
			throw naoEncontrado();
		}
		LOG.info("lead apagado id={}", id);
	}

	/** O corte da retenção: 12 meses antes de agora (relógio injetado). */
	OffsetDateTime corteDaRetencao() {
		return OffsetDateTime.now(relogio).minusMonths(RETENCAO_EM_MESES).truncatedTo(ChronoUnit.MICROS);
	}

	int limpar() {
		OffsetDateTime corte = corteDaRetencao();
		return ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.apagarAtualizadosAntesDe(corte));
	}

	private static ErroHttp naoEncontrado() {
		return new ErroHttp(404, "Lead não encontrado");
	}
}
