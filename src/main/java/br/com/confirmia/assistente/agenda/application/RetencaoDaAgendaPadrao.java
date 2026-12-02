package br.com.confirmia.assistente.agenda.application;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.agenda.PropriedadesDaAgenda;
import br.com.confirmia.assistente.agenda.RetencaoDaAgenda;
import br.com.confirmia.assistente.agenda.infra.RepositorioDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A retenção e a anonimização da agenda (D14, DA18, DA19). Não passam pelo portão: apagar e anonimizar dado pessoal é obrigação com a chave ou a função desligadas, e os dados ficam depois
 * de desligar a função. As contagens vão a log; o mapa do {@code Retencao#expurgar} do atendimento não ganha chave (é contrato).
 */
@Component
@NoPerfilAtendimento
public class RetencaoDaAgendaPadrao implements RetencaoDaAgenda {

	private static final Logger log = LoggerFactory.getLogger(RetencaoDaAgendaPadrao.class);

	private static final Duration PRAZO_DAS_VAGAS = Duration.ofDays(30);

	private final RepositorioDaAgenda repositorio;
	private final TransactionTemplate transacao;
	private final PropriedadesDaAgenda propriedades;

	public RetencaoDaAgendaPadrao(RepositorioDaAgenda repositorio, TransactionTemplate transacao, PropriedadesDaAgenda propriedades) {
		this.repositorio = repositorio;
		this.transacao = transacao;
		this.propriedades = propriedades;
	}

	@Override
	public Map<String, Long> expurgar(Instant agora) {
		Instant limite = agora.minus(Duration.ofDays(propriedades.retencaoDias()));
		var contagens = Objects.requireNonNull(transacao.execute(status -> {
			var c = new LinkedHashMap<String, Long>();
			c.put("compromissos", repositorio.apagarCompromissosAte(limite));
			c.put("bloqueios", repositorio.apagarBloqueiosAte(limite));
			c.put("esperas", repositorio.apagarEsperasEncerradasAte(limite));
			c.put("envios", repositorio.apagarEnviosSemCompromissoAte(limite));
			// AG6, DG6.11: a fila de vagas processadas guarda 30 dias, não o prazo da agenda
			c.put("vagas", repositorio.apagarVagasProcessadasAte(agora.minus(PRAZO_DAS_VAGAS)));
			return c;
		}));
		if (contagens.values().stream().anyMatch(n -> n > 0)) {
			log.info("Agenda: retenção expurgou {}", contagens);
		}
		return contagens;
	}

	@Override
	public int anonimizarTitular(long numeroId, @Nullable Long conversaId, List<String> formasDoTelefone) {
		return Objects.requireNonNull(transacao.execute(status -> repositorio.anonimizarCompromissos(numeroId, conversaId, formasDoTelefone)));
	}
}
