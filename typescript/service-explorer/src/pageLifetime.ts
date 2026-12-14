interface Resource { close(): void }

/** Each rendered route owns its connections, including handshakes that finish after navigation. */
export class PageLifetime {
  private readonly resources = new Set<Resource>();
  private disposed = false;

  get closed(): boolean { return this.disposed; }

  async acquire<T extends Resource>(pending: Promise<T>): Promise<T> {
    const resource = await pending;
    if (this.closed) {
      resource.close();
      throw new Error("Page was closed");
    }
    this.resources.add(resource);
    return resource;
  }

  onClose(close: () => void): void {
    if (this.closed) close();
    else this.resources.add({ close });
  }

  release(resource: Resource | undefined): void {
    if (resource && this.resources.delete(resource)) resource.close();
  }

  close(): void {
    this.disposed = true;
    for (const resource of this.resources) this.release(resource);
  }
}
