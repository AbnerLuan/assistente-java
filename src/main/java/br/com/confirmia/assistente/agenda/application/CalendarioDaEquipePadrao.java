package br.com.confirmia.assistente.agenda.application;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AvisoAoContatoDaAgenda;
import br.com.confirmia.assistente.agenda.CalendarioDaEquipe;
import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.CompromissoVisto;
import br.com.confirmia.assistente.agenda.Conflito;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ContatoDaConversa;
import br.com.confirmia.assistente.agenda.ContatosParaAAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.domain.TextoDaOpcao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** Os casos de uso do calendário da equipe (spec AG3): a ordem dos efeitos do cancelamento, o contato da conversa e os conflitos do horário ocupado. */
@Component
@NoPerfilAtendimento
class CalendarioDaEquipePadrao implements CalendarioDaEquipe {

	static final String PREFIXO_DA_CHAVE = "agenda-cancelado-";
	private static final String OCUPADO = "horario_ocupado";
	private static final Pattern SO_DIGITOS = Pattern.compile("[0-9]+");

	private final OperacoesDaAgenda operacoes;
	private final ConsultasDaAgenda consultas;
	private final ContatosParaAAgenda contatos;
	private final AvisoAoContatoDaAgenda avisoAoContato;

	CalendarioDaEquipePadrao(OperacoesDaAgenda operacoes, ConsultasDaAgenda consultas, ContatosParaAAgenda contatos, AvisoAoContatoDaAgenda avisoAoContato) {
		this.operacoes = operacoes;
		this.consultas = consultas;
		this.contatos = contatos;
		this.avisoAoContato = avisoAoContato;
	}

	// --- marcar ---

	@Override
	public Compromisso marcar(PedidoDeMarcacao pedido) {
		var completo = comContatoDaConversa(pedido);
		try {
			return operacoes.marcar(completo);
		}
		catch (ErroDaAgenda erro) {
			throw comConflitos(erro, () -> conflitosDe(completo, null));
		}
	}

	/** O contato da conversa vem da porta e só de conversa de número apontado para a agenda (DAG3.7). */
	private PedidoDeMarcacao comContatoDaConversa(PedidoDeMarcacao p) {
		Long conversaId = p.contato().conversaId();
		if (conversaId == null) {
			return p;
		}
		if (!consultas.conversaDaAgenda(conversaId)) {
			throw new ErroDaAgenda("conversa_invalida");
		}
		ContatoDaConversa dados = contatos.daConversa(conversaId).orElseThrow(() -> new ErroDaAgenda("conversa_invalida"));
		String nome = p.contato().nome().isBlank() ? dados.nome() : p.contato().nome();
		return new PedidoDeMarcacao(p.agendaId(), p.servicoId(), p.titulo(), p.inicio(), p.fim(), p.recursos(),
				new PedidoDeMarcacao.Contato(conversaId, nome, dados.telefone()),
				p.origem(), p.encaixe(), p.pendente(), p.observacao(), p.waMsgId(), p.autor());
	}

	// --- mover ---

	@Override
	public Compromisso mover(long compromissoId, Instant novoInicio, @Nullable Map<Tipo, Long> recursos, boolean encaixe, Autor autor) {
		CompromissoVisto atual = consultas.compromisso(compromissoId);
		try {
			return operacoes.remarcar(compromissoId, novoInicio, recursos, encaixe, autor);
		}
		catch (ErroDaAgenda erro) {
			throw comConflitos(erro, () -> conflitosDe(pedidoDoMover(atual.compromisso(), novoInicio, recursos, autor), compromissoId));
		}
	}

	/** O pedido que a prévia usaria para o novo horário: o mesmo serviço (ou título e duração) e os recursos escolhidos, ou os de agora. */
	private PedidoDeMarcacao pedidoDoMover(Compromisso c, Instant novoInicio, @Nullable Map<Tipo, Long> escolhidos, Autor autor) {
		Map<Tipo, Long> recursos = escolhidos;
		if (recursos == null) {
			var atuais = new EnumMap<Tipo, Long>(Tipo.class);
			for (RecursoEscolhido r : c.recursos()) {
				atuais.put(r.tipo(), r.id());
			}
			recursos = atuais;
		}
		Instant fim = c.servicoId() == null ? novoInicio.plus(Duration.between(c.inicio(), c.fim())) : null;
		return new PedidoDeMarcacao(c.agendaId(), c.servicoId(), c.servicoId() == null ? c.titulo() : null, novoInicio, fim, recursos,
				new PedidoDeMarcacao.Contato(c.conversaId(), c.contatoNome(), c.contatoTelefone()), Origem.PAINEL, false, false, "", null, autor);
	}

	// --- conflitos do horário ocupado (DAG3.4) ---

	private ErroDaAgenda comConflitos(ErroDaAgenda erro, java.util.function.Supplier<List<Conflito>> conflitos) {
		if (!OCUPADO.equals(erro.codigo()) || !erro.conflitos().isEmpty()) {
			return erro;
		}
		return new ErroDaAgenda(OCUPADO, erro.alternativas(), conflitos.get());
	}

	private List<Conflito> conflitosDe(PedidoDeMarcacao pedido, @Nullable Long movido) {
		try {
			return consultas.previa(pedido, movido).conflitos();
		}
		catch (ErroDaAgenda semPrevia) {
			return List.of();
		}
	}

	// --- cancelar, com ou sem aviso ao contato (DAG3.11) ---

	@Override
	public CancelamentoFeito cancelar(long compromissoId, Autor autor, boolean avisarContato) {
		CompromissoVisto antes = consultas.compromisso(compromissoId);
		// Primeiro o cancelamento grava (a transação da AG1); só depois, fora dela, a mensagem sai: se o envio falhar, o cancelamento vale e a tela diz o desfecho
		operacoes.cancelar(compromissoId, autor);
		String aviso = null;
		Long conversaId = antes.compromisso().conversaId();
		if (avisarContato && conversaId != null) {
			ZoneId fuso = ZoneId.of(consultas.agenda().fuso());
			aviso = avisoAoContato.avisar(conversaId, textoDoCancelamento(antes, fuso), PREFIXO_DA_CHAVE + compromissoId, autor.usuarioId());
		}
		return new CancelamentoFeito(consultas.compromisso(compromissoId).compromisso(), aviso);
	}

	/**
	 * A mensagem padrão, sem observação e sem nada de saúde: "Olá, {nome}! Seu horário de {serviço ou título} ({dia}, às {hora}) foi cancelado. ...". Quando o nome gravado é só o telefone (só
	 * dígitos), a saudação é "Olá!". O dia e a hora são os do texto da opção (DA14).
	 */
	static String textoDoCancelamento(CompromissoVisto visto, ZoneId fuso) {
		Compromisso c = visto.compromisso();
		String oque = visto.servicoNome() != null ? visto.servicoNome() : c.titulo();
		String nome = c.contatoNome().strip();
		String saudacao = nome.isEmpty() || SO_DIGITOS.matcher(nome).matches() ? "Olá!" : "Olá, " + nome + "!";
		return saudacao + " Seu horário de " + oque + " (" + TextoDaOpcao.de(c.inicio(), fuso, null, 0)
				+ ") foi cancelado. Se quiser marcar outro, é só responder aqui.";
	}
}
