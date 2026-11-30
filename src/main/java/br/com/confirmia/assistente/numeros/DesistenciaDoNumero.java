package br.com.confirmia.assistente.numeros;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.limites.PortaoDoNumeroNovo;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.NumeroComConversas;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.numeros.conexao.EstadoDasConexoes;
import br.com.confirmia.assistente.numeros.conexao.StatusDaConexao;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;

/**
 * Spec P1 (D1, D2): o cliente desiste de um número que ele começou a conectar e nunca terminou. Só vale para o que nunca conectou e não tem conversa, e nunca para o principal; quem
 * decide é o servidor. Os sinais de "já conectou" (o schema não guarda o histórico): status conectado, telefone ou LID gravados, ou a Evolution (a fonte da verdade) informando a instância
 * como pareada. Evolution fora do ar: a falha sobe (502) e nada é apagado. A exclusão no banco é condicional e roda sob o lock por cliente da criação de números (O7).
 */
@Component
class DesistenciaDoNumero {

	private static final Logger log = LoggerFactory.getLogger("assistente");
	static final String PRINCIPAL = "numero_principal";
	static final String JA_CONECTOU = "numero_ja_conectou";
	static final String COM_CONVERSAS = "numero_com_conversas";

	private final RepositorioDeNumeros repositorio;
	private final ClienteEvolution evolution;
	private final EstadoDasConexoes estado;
	private final PortaoDoNumeroNovo portao;

	DesistenciaDoNumero(RepositorioDeNumeros repositorio, ClienteEvolution evolution, EstadoDasConexoes estado, PortaoDoNumeroNovo portao) {
		this.repositorio = repositorio;
		this.evolution = evolution;
		this.estado = estado;
		this.portao = portao;
	}

	void desistir(Numero numero) {
		if (numero.principal()) {
			throw new ErroHttp(409, PRINCIPAL);
		}
		if (numero.conversas() > 0) {
			throw new ErroHttp(409, COM_CONVERSAS);
		}
		if (temSinalDeTerConectado(numero)) {
			throw new ErroHttp(409, JA_CONECTOU);
		}
		var naEvolution = evolution.buscar(numero.instancia());
		if (naEvolution.isPresent() && pareada(naEvolution.get())) {
			throw new ErroHttp(409, JA_CONECTOU);
		}
		evolution.excluir(numero.instancia());
		estado.removerPareamento(numero.id());
		estado.esquecer(numero);
		boolean apagou;
		try {
			apagou = portao.sobOLockDosNumeros(() -> repositorio.excluirSeNuncaConectou(numero.id()));
		}
		catch (NumeroComConversas conversas) {
			throw new ErroHttp(409, COM_CONVERSAS);
		}
		if (!apagou) {
			// Conectou (ou virou principal) entre a conferência e a exclusão: a conexão já saiu do serviço de WhatsApp, o painel pede o QR de novo
			throw new ErroHttp(409, JA_CONECTOU);
		}
		log.info("Número {} (instância {}) apagado por desistência do cliente", numero.id(), numero.instancia());
	}

	private static boolean temSinalDeTerConectado(Numero numero) {
		return StatusDaConexao.CONECTADO.valor().equals(numero.status()) || numero.telefone() != null || numero.botLid() != null;
	}

	private static boolean pareada(tools.jackson.databind.JsonNode item) {
		var situacao = item.get("connectionStatus");
		return (situacao != null && situacao.isString() && "open".equals(situacao.asString())) || ClienteEvolution.verdadeiro(item.get("ownerJid"));
	}
}
