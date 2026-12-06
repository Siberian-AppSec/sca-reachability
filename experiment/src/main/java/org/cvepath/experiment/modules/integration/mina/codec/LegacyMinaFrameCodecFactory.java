package org.cvepath.experiment.modules.integration.mina.codec;

import org.apache.mina.core.session.IoSession;
import org.apache.mina.filter.codec.CumulativeProtocolDecoder;
import org.apache.mina.filter.codec.ProtocolCodecFactory;
import org.apache.mina.filter.codec.ProtocolDecoder;
import org.apache.mina.filter.codec.ProtocolDecoderException;
import org.apache.mina.filter.codec.ProtocolDecoderOutput;
import org.apache.mina.filter.codec.ProtocolEncoder;
import org.apache.mina.filter.codec.ProtocolEncoderAdapter;
import org.apache.mina.filter.codec.ProtocolEncoderOutput;

import org.apache.mina.core.buffer.IoBuffer;

/**
 * Транспортный codec устаревшего бинарного канала обмена метаданными.
 *
 * <p>Выполняет только фреймирование байтов: кадр = 4-байтовый big-endian префикс
 * длины полезной нагрузки + сама полезная нагрузка. Кодек не создаёт
 * {@link java.io.ObjectInputStream} и не десериализует Java-объекты: декодер
 * передаёт полезную нагрузку кадра дальше как {@link IoBuffer}, чтобы
 * преобразование выполнялось на стороне Camel-маршрута.</p>
 */
public final class LegacyMinaFrameCodecFactory implements ProtocolCodecFactory {

    /** Размер префикса длины кадра, байт. */
    public static final int LENGTH_PREFIX_BYTES = 4;

    /** Максимальный размер полезной нагрузки кадра, байт (защита от исчерпания памяти). */
    public static final int MAX_FRAME_BYTES = 1024 * 1024;

    private final ProtocolEncoder encoder = new LegacyMinaFrameEncoder();
    private final ProtocolDecoder decoder = new LegacyMinaFrameDecoder();

    @Override
    public ProtocolEncoder getEncoder(IoSession session) {
        return encoder;
    }

    @Override
    public ProtocolDecoder getDecoder(IoSession session) {
        return decoder;
    }

    /**
     * Декодер накапливает принятые TCP-фрагменты (CumulativeProtocolDecoder)
     * и выделяет из них полные кадры. Полезная нагрузка копируется в новый
     * IoBuffer и передаётся в маршрут без какой-либо интерпретации.
     */
    private static final class LegacyMinaFrameDecoder extends CumulativeProtocolDecoder {

        @Override
        protected boolean doDecode(IoSession session, IoBuffer in, ProtocolDecoderOutput out) throws Exception {
            if (in.remaining() < LENGTH_PREFIX_BYTES) {
                // префикс длины ещё не принят целиком
                return false;
            }
            in.mark();
            int frameLength = in.getInt();
            if (frameLength < 0 || frameLength > MAX_FRAME_BYTES) {
                throw new ProtocolDecoderException("Недопустимая длина кадра: " + frameLength);
            }
            if (in.remaining() < frameLength) {
                // полезная нагрузка ещё не принята целиком — ждём накопления
                in.reset();
                return false;
            }
            IoBuffer frame = IoBuffer.allocate(frameLength);
            if (frameLength > 0) {
                byte[] payload = new byte[frameLength];
                in.get(payload);
                frame.put(payload);
            }
            frame.flip();
            out.write(frame);
            return true;
        }

        @Override
        public void dispose(IoSession session) throws Exception {
            // состояние декодера не накапливается в сессии
        }
    }

    /**
     * Кодер собирает исходящее сообщение в кадр с тем же префиксом длины.
     * Поддерживает только байтовые типы (byte[], IoBuffer); попытка отправить
     * произвольный объект завершается ошибкой кодирования, а не сериализацией.
     */
    private static final class LegacyMinaFrameEncoder extends ProtocolEncoderAdapter {

        @Override
        public void encode(IoSession session, Object message, ProtocolEncoderOutput out) throws Exception {
            if (!(message instanceof byte[] bytes) && !(message instanceof IoBuffer)) {
                throw new org.apache.mina.filter.codec.ProtocolEncoderException(
                        "Тип исходящего сообщения не поддерживается каналом: " + message.getClass().getName());
            }
            IoBuffer payload;
            if (message instanceof byte[] b) {
                payload = IoBuffer.wrap(b);
            } else {
                payload = (IoBuffer) message;
                payload.mark();
            }
            try {
                int length = payload.remaining();
                IoBuffer frame = IoBuffer.allocate(LENGTH_PREFIX_BYTES + length);
                frame.putInt(length);
                frame.put(payload);
                frame.flip();
                out.write(frame);
            } finally {
                if (message instanceof IoBuffer) {
                    payload.reset();
                }
            }
        }
    }
}
