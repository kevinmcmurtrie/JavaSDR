package us.pixelmemory.kevin.sdr;

@FunctionalInterface
public interface FloatTripleConsumer<T extends Throwable> {
	void accept(float a, float b, float c) throws T;
}
