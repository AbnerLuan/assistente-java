package br.com.confirmia.assistente.atendimento.agenda;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.AvisosDaAgenda;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.agenda.VisaoDaConfiguracao;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.seguranca.ExigePermissao;
import br.com.confirmia.assistente.base.seguranca.Sessao;
import br.com.confirmia.assistente.base.seguranca.SoNoAtendimento;

/**
 * {@code GET /api/cliente/agenda/situacao} (AG8, DG8.6): a situação da agenda do cliente para a aba Agenda da ficha da equipe (que a lê pelo acesso da visita, nunca pela camada da equipe).
 * Função {@code agenda} (ver). Diferente das outras rotas da agenda, com a função desligada ela responde {@code {"ligada": false}} em vez de 404: é justamente o que a ficha precisa mostrar.
 * Não cria agenda: sem agenda ainda, a função está ligada e o resto vem zerado.
 */
@RestController
@NoPerfilAtendimento
class SituacaoDaAgendaController {

	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final AvisosDaAgenda avisos;
	private final GrupoConfiguradoDaAgenda grupo;

	SituacaoDaAgendaController(PortaoDaAgenda portao, ConsultasDaAgenda consultas, AvisosDaAgenda avisos, GrupoConfiguradoDaAgenda grupo) {
		this.portao = portao;
		this.consultas = consultas;
		this.avisos = avisos;
		this.grupo = grupo;
	}

	@GetMapping("/api/cliente/agenda/situacao")
	@SoNoAtendimento
	@ExigePermissao(funcao = "agenda", nivel = "ver")
	SituacaoDaAgenda situacao(@RequestAttribute(Sessao.ATRIBUTO) Sessao sessao) {
		// Só a ficha da equipe lê o retrato: o membro sem acesso aberto e o usuário do cliente recebem 403 (como o uso da IA)
		if (sessao.equipe() == null || !sessao.equipe().comAcesso()) {
			throw new ErroHttp(403, "master");
		}
		if (!portao.valeParaCliente()) {
			return SituacaoDaAgenda.desligada();
		}
		VisaoDaConfiguracao visao;
		try {
			visao = consultas.configuracao();
		}
		catch (ErroDaAgenda semAgenda) {
			return new SituacaoDaAgenda(true, false, null, null, new SituacaoDaAgenda.Servicos(0, 0), new SituacaoDaAgenda.Recursos(0, 0, 0),
					new SituacaoDaAgenda.Numeros(0, List.of()), false, null, null, null, false);
		}
		Agenda agenda = visao.agenda();
		long ativos = visao.servicos().stream().filter(s -> s.servico().ativo()).count();
		long marcaveis = visao.servicos().stream().filter(s -> s.servico().ativo() && s.servico().iaPodeMarcar()).count();
		var numeros = consultas.numerosDaAgenda(agenda.idGravado());
		return new SituacaoDaAgenda(true, agenda.ativa(), agenda.modoIa(), agenda.fuso(), new SituacaoDaAgenda.Servicos(ativos, marcaveis),
				new SituacaoDaAgenda.Recursos(recursos(visao, Tipo.PROFISSIONAL), recursos(visao, Tipo.SALA), recursos(visao, Tipo.EQUIPAMENTO)),
				new SituacaoDaAgenda.Numeros(numeros.size(), numeros), grupo.em(numeros),
				new SituacaoDaAgenda.Confirmacao(agenda.confirmacaoAtiva(), agenda.confirmacaoHora()),
				new SituacaoDaAgenda.Lembrete(agenda.lembreteMinAntes() != null, agenda.lembreteMinAntes()), agenda.listaDeEspera(), avisosAoDono());
	}

	private static long recursos(VisaoDaConfiguracao visao, Tipo tipo) {
		return visao.recursos().stream().filter(r -> r.recurso().ativo() && r.recurso().tipo() == tipo).count();
	}

	/** Os avisos ao dono estão ligados? Há telefone do dono cadastrado e ao menos um aviso ligado (AG7, {@code agenda.avisos_json} e {@code agenda_aviso_telefone}). */
	private boolean avisosAoDono() {
		var visao = avisos.ver();
		return !visao.telefones().isEmpty() && visao.avisos().values().stream().anyMatch(Boolean::booleanValue);
	}
}
